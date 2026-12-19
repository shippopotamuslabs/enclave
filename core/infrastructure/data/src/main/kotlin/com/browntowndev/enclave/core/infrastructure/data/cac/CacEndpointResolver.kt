package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacEffectiveEndpointPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.normalizeCacMcpUrl
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single owner of CAC endpoint resolution (ENC-1030), shared by the
 * session port, the connection tester, and — through
 * [CacEffectiveEndpointPort] — the session lifecycle's binding pinning.
 *
 * Two endpoint modes:
 *
 * - A user-configured daemon URL in the persisted CAC settings wins:
 *   the daemon URL comes from the settings and the bearer credential is
 *   the stored MCP password from [CacCredentialPort].
 * - With no configured URL, the ENC-1030 `cacGateway` Firebase Function
 *   is the endpoint and the bearer credential is the signed-in user's
 *   Firebase ID token from [FirebaseIdTokenProvider]. The gateway
 *   resolves the tenant from that token alone; the stored MCP password
 *   is never consulted in this mode. Signed-out (no token) resolves to
 *   [CacRemoteException.NotConfigured], never to a configuration prompt.
 *
 * The per-caller fallback policy stays explicit at the call sites:
 * [resolveEndpoint] applies the session port's gateway fallback, while
 * [resolveDaemonEndpoint] serves the connection tester, which always
 * requires an explicit daemon URL/password (draft values override the
 * stored ones) and never falls back to the gateway.
 */
@Singleton
class CacEndpointResolver
    @Inject
    constructor(
        private val settingsPort: SettingsPort,
        private val credentialPort: CacCredentialPort,
        private val idTokenProvider: FirebaseIdTokenProvider,
        private val gatewayUrlProvider: CacGatewayUrlProvider,
    ) : CacEffectiveEndpointPort {
        /**
         * Resolves the session port's endpoint, or throws
         * [CacRemoteException.NotConfigured]. A configured daemon URL
         * selects the direct-daemon mode; otherwise the ENC-1030
         * gateway is the default and the ID token is the credential.
         * A failing token fetch is mapped onto
         * [CacRemoteException.TransportIo] so no Firebase or coroutines
         * exception escapes the port boundary.
         */
        internal suspend fun resolveEndpoint(): CacEndpoint {
            val daemonUrl = configuredDaemonUrl()
            if (daemonUrl.isNotBlank()) {
                val password = credentialPort.getCacMcpPassword()
                if (password.isNullOrBlank()) {
                    throw CacRemoteException.NotConfigured
                }
                return CacEndpoint(mcpUrl = normalizeCacMcpUrl(daemonUrl), bearerToken = password)
            }
            return gatewayEndpoint()
        }

        /** Dashboard bearer (ENC-1024): fetch failure → TransportIo, signed-out → NotConfigured. */
        internal suspend fun dashboardBearerToken(): String {
            val idToken =
                suspendRunCatching { idTokenProvider.idToken() }
                    .getOrElse { failure -> throw CacRemoteException.TransportIo(failure) }
            if (idToken.isNullOrBlank()) throw CacRemoteException.NotConfigured
            return idToken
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

        /**
         * Resolves a direct-daemon endpoint for the connection tester:
         * non-blank draft values override the stored URL/password, and
         * both are required. There is deliberately no gateway fallback
         * here; the tester proves a daemon configuration, not the
         * zero-configuration gateway path.
         */
        internal suspend fun resolveDaemonEndpoint(
            urlOverride: String?,
            passwordOverride: String?,
        ): CacEndpoint {
            val url = urlOverride?.takeIf { it.isNotBlank() } ?: configuredDaemonUrl()
            val password =
                passwordOverride?.takeIf { it.isNotBlank() }
                    ?: credentialPort.getCacMcpPassword()
            if (url.isBlank() || password.isNullOrBlank()) {
                throw CacRemoteException.NotConfigured
            }
            return CacEndpoint(mcpUrl = normalizeCacMcpUrl(url), bearerToken = password)
        }

        override suspend fun effectiveEndpointUrl(): String {
            val daemonUrl = configuredDaemonUrl()
            if (daemonUrl.isNotBlank()) return normalizeCacMcpUrl(daemonUrl)
            return gatewayUrlProvider.gatewayUrl() ?: throw CacRemoteException.NotConfigured
        }

        override suspend fun effectiveEndpointUrlOrNull(): String? {
            val daemonUrl = configuredDaemonUrl()
            if (daemonUrl.isNotBlank()) {
                return suspendRunCatching { normalizeCacMcpUrl(daemonUrl) }.getOrNull()
            }
            return gatewayUrlProvider.gatewayUrl()
        }

        private suspend fun configuredDaemonUrl(): String =
            settingsPort.settingsFlow
                .first()
                .cacConfig
                .daemonUrl
    }
