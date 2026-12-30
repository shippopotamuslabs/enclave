package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacEffectiveEndpointPort
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single owner of CAC endpoint resolution (ENC-1030/ENC-1032), shared
 * by the session port and — through [CacEffectiveEndpointPort] — the
 * session lifecycle's binding pinning.
 *
 * Production always uses the ENC-1030 `cacGateway` Firebase Function.
 * The bearer credential is the signed-in user's Firebase ID token from
 * [FirebaseIdTokenProvider]. The gateway resolves the tenant from that
 * token alone. Signed-out (no token) resolves to
 * [CacRemoteException.NotConfigured], never to a configuration prompt.
 *
 * A stored daemon URL from older installs is ignored. Debug builds may
 * supply a [CacEndpoint] through [CacDaemonOverrideProvider];
 * release builds bind a provider that always returns null.
 */
@Singleton
class CacEndpointResolver
    @Inject
    constructor(
        private val idTokenProvider: FirebaseIdTokenProvider,
        private val gatewayUrlProvider: CacGatewayUrlProvider,
        private val daemonOverrideProvider: CacDaemonOverrideProvider,
        private val okHttpClient: OkHttpClient = OkHttpClient(),
    ) : CacEffectiveEndpointPort {

        @Volatile
        private var cachedReachable: Boolean? = null

        @Volatile
        private var cachedAtNanos: Long = 0L
        /**
         * Resolves the session port's endpoint, or throws
         * [CacRemoteException.NotConfigured]. A debug override wins when
         * present; otherwise the ENC-1030 gateway is the endpoint and
         * the ID token is the credential. A failing token fetch is
         * mapped onto [CacRemoteException.TransportIo] so no Firebase
         * or coroutines exception escapes the port boundary.
         */
        internal suspend fun resolveEndpoint(): CacEndpoint {
            daemonOverrideProvider.override()?.let { return it }
            return gatewayEndpoint()
        }

        /**
         * Dashboard base URL. A debug override stays debug-only (release binds a null provider);
         * production is always the gateway.
         */
        internal fun dashboardBaseUrl(): String? {
            daemonOverrideProvider.override()?.let { override ->
                val uri =
                    try {
                        URI(override.mcpUrl)
                    } catch (_: URISyntaxException) {
                        return null
                    }
                val scheme = uri.scheme?.takeIf { it.isNotBlank() }
                val authority = uri.authority?.takeIf { it.isNotBlank() }
                if (scheme == null || authority == null || !uri.isValidDashboardOrigin()) return null
                return "$scheme://$authority"
            }
            return gatewayUrlProvider.gatewayUrl()?.takeIf { it.isNotBlank() }
        }

        /** Dashboard bearer (ENC-1024): fetch failure → TransportIo, signed-out → NotConfigured. */
        internal suspend fun dashboardBearerToken(forceRefresh: Boolean = false): String {
            val idToken =
                suspendRunCatching { if (forceRefresh) idTokenProvider.freshIdToken() else idTokenProvider.idToken() }
                    .getOrElse { failure -> throw CacRemoteException.TransportIo(failure) }
            if (idToken.isNullOrBlank()) throw CacRemoteException.NotConfigured
            return idToken
        }

        /**
         * Gateway endpoint carrying a force-refreshed ID token, for the
         * single 401 retry (ENC-1312). Null when no refresh can help: a
         * debug daemon override is in play (its bearer is not an ID
         * token), the fresh token is blank, or no gateway is configured.
         */
        internal suspend fun refreshedGatewayEndpoint(): CacEndpoint? {
            if (daemonOverrideProvider.override() != null) return null
            val freshToken = suspendRunCatching { idTokenProvider.freshIdToken() }.getOrNull()
            val gatewayUrl = gatewayUrlProvider.gatewayUrl()
            if (freshToken.isNullOrBlank() || gatewayUrl == null) return null
            return CacEndpoint(mcpUrl = gatewayUrl, bearerToken = freshToken)
        }

        /** Gateway-mode endpoint: the ID token is the credential; see [resolveEndpoint]. */
        private suspend fun gatewayEndpoint(): CacEndpoint {
            val idToken =
                suspendRunCatching { idTokenProvider.idToken() }
                    .getOrElse { failure -> throw CacRemoteException.TransportIo(failure) }
            val gatewayUrl = gatewayUrlProvider.gatewayUrl()
            if (idToken.isNullOrBlank() || gatewayUrl == null) {
                throw CacRemoteException.NotConfigured
            }
            return CacEndpoint(mcpUrl = gatewayUrl, bearerToken = idToken)
        }

        override suspend fun effectiveEndpointUrl(): String {
            daemonOverrideProvider.override()?.let { return it.mcpUrl }
            return gatewayUrlProvider.gatewayUrl() ?: throw CacRemoteException.NotConfigured
        }

        override suspend fun effectiveEndpointUrlOrNull(): String? {
            daemonOverrideProvider.override()?.let { return it.mcpUrl }
            return gatewayUrlProvider.gatewayUrl()
        }

        /**
         * Reachability probe for the ENC-1092 document-routing switch:
         * any HTTP response from the gateway counts as reachable (auth
         * failures included — the gateway is up); transport failure
         * counts as unreachable. Cached briefly so turn preparation
         * does not probe per message.
         */
        override suspend fun isEndpointReachable(): Boolean = probeEndpoint().isReachable

        /**
         * Live/cached probe (ENC-1354): a cache hit inside
         * [REACHABLE_CACHE_NANOS] reports the CACHED variants; a fresh
         * gateway probe reports the LIVE variants. No resolvable
         * endpoint reports [EndpointProbeResult.NO_ENDPOINT].
         */
        override suspend fun probeEndpoint(): EndpointProbeResult {
            val endpoint = effectiveEndpointUrlOrNull() ?: return EndpointProbeResult.NO_ENDPOINT
            val now = System.nanoTime()
            cachedReachable?.let { cached ->
                if (now - cachedAtNanos < REACHABLE_CACHE_NANOS) {
                    return if (cached) EndpointProbeResult.REACHABLE_CACHED else EndpointProbeResult.UNREACHABLE_CACHED
                }
            }
            val reachable = probeReachable(endpoint)
            cachedReachable = reachable
            cachedAtNanos = now
            return if (reachable) EndpointProbeResult.REACHABLE_LIVE else EndpointProbeResult.UNREACHABLE_LIVE
        }

        private suspend fun probeReachable(endpoint: String): Boolean {
            val base = endpoint.trimEnd('/').removeSuffix("/mcp")
            val client = okHttpClient.newBuilder().callTimeout(2, TimeUnit.SECONDS).build()
            val request = Request.Builder().url("$base/api/environments").get().build()
            return withContext(Dispatchers.IO) {
                try {
                    client.newCall(request).execute().use { true }
                } catch (_: IOException) {
                    false
                } catch (_: IllegalArgumentException) {
                    false
                }
            }
        }

        private companion object {
            const val REACHABLE_CACHE_NANOS: Long = 30_000_000_000L
        }
    }

private const val MAX_DASHBOARD_PORT = 65535

private fun URI.isValidDashboardOrigin(): Boolean =
    scheme?.lowercase() in setOf("http", "https") &&
        !host.isNullOrBlank() &&
        (port == -1 || port in 1..MAX_DASHBOARD_PORT)
