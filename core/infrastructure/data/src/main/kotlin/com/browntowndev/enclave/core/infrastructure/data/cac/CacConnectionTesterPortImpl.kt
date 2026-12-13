package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacConnectionTestRequest
import com.browntowndev.enclave.application.port.cac.CacConnectionTesterPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.normalizeCacMcpUrl
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [CacConnectionTesterPort] implementation over [CacMcpClient] (ENC-387).
 *
 * Resolves the effective candidate endpoint at call time (draft URL/password
 * override stored values; blank draft fields fall back to stored), performs
 * a fresh handshake, then env.list. Transport/configuration failures are
 * mapped onto [CacConnectionDiagnostic] here, at the infrastructure
 * boundary that owns the wire; an env.list failure after a proven handshake
 * degrades to success with an empty list (auth and protocol are already
 * proven). The password is sent as a header only and never appears in the
 * result or any exception this type returns.
 */
@Singleton
class CacConnectionTesterPortImpl
    @Inject
    constructor(
        private val client: CacMcpClient,
        private val settingsPort: SettingsPort,
        private val credentialPort: CacCredentialPort,
        private val loggingPort: LoggingPort,
    ) : CacConnectionTesterPort {
        override suspend fun testConnection(request: CacConnectionTestRequest): CacConnectionTestResult {
            val endpoint =
                try {
                    candidateEndpoint(request)
                } catch (error: CacRemoteException) {
                    return CacConnectionTestResult.Failure(error.toDiagnostic())
                }
            try {
                client.handshake(endpoint)
            } catch (error: CacRemoteException) {
                return CacConnectionTestResult.Failure(error.toDiagnostic())
            }
            val environments =
                try {
                    decodeCacPayload<List<CacEnvironmentDto>>(
                        client.callTool(endpoint, "env.list", buildJsonObject {}),
                    ).map { it.toDomain() }
                } catch (error: CacRemoteException) {
                    loggingPort.warning(
                        TAG,
                        "CAC env.list failed after a successful handshake; returning empty environments (" +
                            error.javaClass.simpleName +
                            ")",
                    )
                    return CacConnectionTestResult.Success(
                        environments = emptyList(),
                        diagnostic = CacConnectionDiagnostic.ENV_LIST_FAILED,
                    )
                }
            return CacConnectionTestResult.Success(environments = environments)
        }

        private suspend fun candidateEndpoint(request: CacConnectionTestRequest): CacEndpoint {
            val storedUrl =
                settingsPort.settingsFlow
                    .first()
                    .cacConfig.daemonUrl
            val url = request.url?.takeIf { it.isNotBlank() } ?: storedUrl
            val password =
                request.enteredPassword?.takeIf { it.isNotBlank() }
                    ?: credentialPort.getCacMcpPassword()
            if (url.isBlank() || password.isNullOrBlank()) {
                throw CacRemoteException.NotConfigured
            }
            return CacEndpoint(mcpUrl = normalizeCacMcpUrl(url), password = password)
        }

        private fun CacRemoteException.toDiagnostic(): CacConnectionDiagnostic =
            when (this) {
                CacRemoteException.NotConfigured -> CacConnectionDiagnostic.NOT_CONFIGURED
                CacRemoteException.InvalidUrl -> CacConnectionDiagnostic.INVALID_URL
                CacRemoteException.Unauthorized -> CacConnectionDiagnostic.UNAUTHORIZED
                is CacRemoteException.Unreachable -> CacConnectionDiagnostic.UNREACHABLE
                CacRemoteException.NotMcpEndpoint -> CacConnectionDiagnostic.NOT_MCP_ENDPOINT
                is CacRemoteException.TransportIo -> CacConnectionDiagnostic.TRANSPORT_IO
                // Handshake-phase daemon/protocol errors read as a non-MCP
                // answer; SessionGone cannot occur without a session (the
                // exhaustive branch keeps new subtypes from slipping through).
                is CacRemoteException.DaemonError -> CacConnectionDiagnostic.NOT_MCP_ENDPOINT
                is CacRemoteException.SessionGone -> CacConnectionDiagnostic.ENV_LIST_FAILED
            }

        private companion object {
            const val TAG = "CacConnectionTester"
        }
    }
