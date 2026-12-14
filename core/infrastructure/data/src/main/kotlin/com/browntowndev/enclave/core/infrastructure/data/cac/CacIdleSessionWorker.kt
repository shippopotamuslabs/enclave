package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.cac.StopIdleCacSessionsUseCase
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * Periodic idle check for bound CAC sessions (ENC-389): delegates the
 * decision to StopIdleCacSessionsUseCase (application layer owns policy;
 * this worker is transport only). Unreachable-daemon evaluations are
 * no-ops inside the use case, so a successful run simply means "checked";
 * unexpected failures retry with backoff and the next periodic run
 * re-evaluates regardless. Bindings are never force-closed from here.
 * Operation-outcome emission (ENC-842) follows the ENC-834 wrapper
 * pattern: exactly one outcome per invocation.
 */
@HiltWorker
class CacIdleSessionWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val stopIdleCacSessionsUseCase: StopIdleCacSessionsUseCase,
        private val loggingPort: LoggingPort,
        private val telemetryEventPort: TelemetryEventPort,
        private val clock: Clock,
    ) : CoroutineWorker(context, params) {
        companion object {
            const val TAG = "CacIdleSessionWorker"
            const val OPERATION_NAME = "cac.session.idle.check"
        }

        private var pendingFailure: WorkerFailureContext? = null

        override suspend fun doWork(): Result {
            pendingFailure = null
            val startedMs = clock.currentTimeMillis()
            val result = runWork()
            emitOutcomeFor(result, startedMs)
            return result
        }

        private suspend fun runWork(): Result =
            try {
                val stopped = stopIdleCacSessionsUseCase()
                loggingPort.debug(TAG, "CAC idle check finished; stopped $stopped session(s)")
                Result.success()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                loggingPort.warning(
                    TAG,
                    "CAC idle check failed (" + error.javaClass.simpleName + "); retrying",
                )
                val errorType = cacOperationErrorType(error)
                recordFailure(errorType, "${errorType.code} after ${runAttemptCount + 1} attempts", error)
                Result.retry()
            }

        private fun recordFailure(
            errorType: OperationErrorType,
            boundedMessage: String,
            throwable: Throwable? = null,
        ) {
            pendingFailure = WorkerFailureContext(errorType, boundedMessage, throwable)
        }

        private suspend fun emitOutcomeFor(
            result: Result,
            startedMs: Long,
        ) {
            WorkerOperationTelemetry.emitForResult(
                telemetryEventPort = telemetryEventPort,
                logger = loggingPort,
                tag = TAG,
                operationName = OPERATION_NAME,
                result = result,
                startedMs = startedMs,
                nowMs = clock.currentTimeMillis(),
                retryAttempt = runAttemptCount,
                pendingFailure = pendingFailure,
                retryFallbackMessage = "cac_idle_retry",
                failureFallbackMessage = "cac_idle_failed",
            )
        }
    }

private fun cacOperationErrorType(error: Throwable): OperationErrorType =
    when (error) {
        is CacRemoteException.Unreachable -> OperationErrorType.NETWORK_OFFLINE
        is CacRemoteException.TransportIo -> OperationErrorType.NETWORK_OFFLINE
        CacRemoteException.Unauthorized -> OperationErrorType.AUTH_UNAUTHENTICATED
        is CacRemoteException.SessionGone -> OperationErrorType.RESOURCE_NOT_FOUND
        CacRemoteException.NotConfigured -> OperationErrorType.VALIDATION_FAILED
        CacRemoteException.InvalidUrl -> OperationErrorType.VALIDATION_FAILED
        CacRemoteException.NotMcpEndpoint -> OperationErrorType.VALIDATION_FAILED
        else -> DownloadHttpErrors.operationErrorType(error)
    }
