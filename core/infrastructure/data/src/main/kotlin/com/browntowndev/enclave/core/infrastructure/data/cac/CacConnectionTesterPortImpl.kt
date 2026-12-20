package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacConnectionTestRequest
import com.browntowndev.enclave.application.port.cac.CacConnectionTesterPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.normalizeCacMcpUrl
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [CacConnectionTesterPort] implementation over [CacMcpClient] (ENC-387).
 *
 * Resolves the candidate daemon endpoint at call time from the draft
 * URL/password, falling back to stored values (no gateway fallback), performs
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
        private val telemetryEventPort: TelemetryEventPort,
        private val clock: Clock,
    ) : CacConnectionTesterPort {
        override suspend fun testConnection(request: CacConnectionTestRequest): CacConnectionTestResult {
            val startedMs = clock.currentTimeMillis()
            val result = runConnectionTest(request)
            emitConnectionTestOutcome(result, startedMs)
            return result
        }

        /**
         * The handshake/env.list probe. Typed failures return as
         * [CacConnectionTestResult.Failure]; any other throwable (settings
         * read failure, cancellation) propagates unemitted so the caller's
         * handler stays the single recorder for that path (ENC-843).
         */
        private suspend fun runConnectionTest(request: CacConnectionTestRequest): CacConnectionTestResult {
            val endpoint =
                try {
                    candidateEndpoint(request)
                } catch (error: CacRemoteException) {
                    return CacConnectionTestResult.Failure(error.toConnectionDiagnostic())
                }
            try {
                client.handshake(endpoint)
            } catch (error: CacRemoteException) {
                return CacConnectionTestResult.Failure(error.toConnectionDiagnostic())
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

        /**
         * The tester's fallback policy, kept explicit at this call site:
         * the request's draft values override the stored configuration,
         * and a direct-daemon URL/password is always required — the
         * ENC-1030 gateway fallback is the session port's policy, not
         * the tester's.
         */
        private suspend fun candidateEndpoint(request: CacConnectionTestRequest): CacEndpoint {
            val url =
                request.url?.takeIf { it.isNotBlank() }
                    ?: settingsPort.settingsFlow.first().cacConfig.daemonUrl
            val password =
                request.enteredPassword?.takeIf { it.isNotBlank() }
                    ?: credentialPort.getCacMcpPassword()
            if (url.isBlank() || password.isNullOrBlank()) {
                throw CacRemoteException.NotConfigured
            }
            return CacEndpoint(mcpUrl = normalizeCacMcpUrl(url), bearerToken = password)
        }

        /**
         * Emits the single operation outcome for one connection test
         * (ENC-843): SUCCESS when the probe completes (including the
         * env.list-degraded success, where auth is already proven),
         * EXPECTED failure with the diagnostic's bounded error type
         * otherwise. Emission failure degrades to a local warning and
         * never changes the returned result.
         */
        private suspend fun emitConnectionTestOutcome(
            result: CacConnectionTestResult,
            startedMs: Long,
        ) {
            val nowMs = clock.currentTimeMillis()
            val outcome =
                when (result) {
                    is CacConnectionTestResult.Success ->
                        OperationOutcome(
                            eventId = UUID.randomUUID().toString(),
                            timestampMs = nowMs,
                            operationName = OPERATION_NAME,
                            outcome = OperationOutcomeKind.SUCCESS,
                            latencyMs = (nowMs - startedMs).coerceAtLeast(0L),
                        )
                    is CacConnectionTestResult.Failure ->
                        OperationOutcome(
                            eventId = UUID.randomUUID().toString(),
                            timestampMs = nowMs,
                            operationName = OPERATION_NAME,
                            outcome = OperationOutcomeKind.FAILURE,
                            failureClass = FailureClassification.EXPECTED,
                            errorType = result.diagnostic.operationErrorType(),
                            errorMessage = "cac_connection_${result.diagnostic.name.lowercase()}",
                            latencyMs = (nowMs - startedMs).coerceAtLeast(0L),
                        )
                }
            suspendRunCatching {
                telemetryEventPort.emitOperationOutcome(outcome)
            }.exceptionOrNull()?.let { failure ->
                // Guarded like WorkerOperationTelemetry: a throwing
                // fallback warning must never change the returned result.
                try {
                    loggingPort.warning(
                        TAG,
                        "Failed to emit CAC connection test outcome: ${failure::class.simpleName}",
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Secondary logging failure: emission already failed.
                }
            }
        }

        private companion object {
            const val TAG = "CacConnectionTester"
            const val OPERATION_NAME = "cac.connection.test"
        }
    }


/** Bounded telemetry taxonomy for a typed connection-test diagnostic (ENC-843). */
private fun CacConnectionDiagnostic.operationErrorType(): OperationErrorType =
    when (this) {
        CacConnectionDiagnostic.NOT_CONFIGURED -> OperationErrorType.VALIDATION_FAILED
        CacConnectionDiagnostic.INVALID_URL -> OperationErrorType.VALIDATION_FAILED
        CacConnectionDiagnostic.UNAUTHORIZED -> OperationErrorType.AUTH_UNAUTHENTICATED
        CacConnectionDiagnostic.UNREACHABLE -> OperationErrorType.NETWORK_OFFLINE
        CacConnectionDiagnostic.NOT_MCP_ENDPOINT -> OperationErrorType.VALIDATION_FAILED
        CacConnectionDiagnostic.TRANSPORT_IO -> OperationErrorType.UNKNOWN
        CacConnectionDiagnostic.ENV_LIST_FAILED -> OperationErrorType.UNKNOWN
    }
