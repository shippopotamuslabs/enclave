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
 * The single owner of CAC endpoint resolution (ENC-1030/ENC-1032), shared
 * by the session port, the connection tester, and — through
 * [CacEffectiveEndpointPort] — the session lifecycle's binding pinning.
 *
 * Production always uses the ENC-1030 `cacGateway` Firebase Function.
 * The bearer credential is the signed-in user's Firebase ID token from
 * [FirebaseIdTokenProvider]. The gateway resolves the tenant from that
 * token alone. Signed-out (no token) resolves to
 * [CacRemoteException.NotConfigured], never to a configuration prompt.
 *
 * A stored daemon URL from older installs is ignored. Debug builds may
 * supply a [CacDaemonOverride] through [CacDaemonOverrideProvider];
 * release builds bind a provider that always returns null.
 *
 * [resolveDaemonEndpoint] remains only for the settings connection
 * tester until that screen is removed.
 */
@Singleton
class CacEndpointResolver
    @Inject
    constructor(
        private val settingsPort: SettingsPort,
        private val credentialPort: CacCredentialPort,
        private val idTokenProvider: FirebaseIdTokenProvider,
        private val gatewayUrlProvider: CacGatewayUrlProvider,
        private val daemonOverrideProvider: CacDaemonOverrideProvider,
    ) : CacEffectiveEndpointPort {
        /**
         * Resolves the session port's endpoint, or throws
         * [CacRemoteException.NotConfigured]. A debug override wins when
         * present; otherwise the ENC-1030 gateway is the endpoint and
         * the ID token is the credential. A failing token fetch is
         * mapped onto [CacRemoteException.TransportIo] so no Firebase
         * or coroutines exception escapes the port boundary.
         */
        internal suspend fun resolveEndpoint(): CacEndpoint {
            daemonOverrideProvider.override()?.let { override ->
                return CacEndpoint(mcpUrl = override.mcpUrl, bearerToken = override.bearerToken)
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
            daemonOverrideProvider.override()?.let { return it.mcpUrl }
            return gatewayUrlProvider.gatewayUrl() ?: throw CacRemoteException.NotConfigured
        }

        override suspend fun effectiveEndpointUrlOrNull(): String? {
            daemonOverrideProvider.override()?.let { return it.mcpUrl }
            return gatewayUrlProvider.gatewayUrl()
        }

        private suspend fun configuredDaemonUrl(): String =
            settingsPort.settingsFlow
                .first()
                .cacConfig
                .daemonUrl
    }
