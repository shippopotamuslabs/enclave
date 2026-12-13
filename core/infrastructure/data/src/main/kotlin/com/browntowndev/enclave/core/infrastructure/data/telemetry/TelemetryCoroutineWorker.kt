package com.browntowndev.enclave.core.infrastructure.data.telemetry

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock

/**
 * Per-invocation failure recorder handed to
 * [TelemetryCoroutineWorker.runWork]: a fresh instance is created by the
 * `doWork()` template for every invocation, so failure detail can never
 * leak from one run into the next (no mutable worker field, no reset).
 */
class WorkerFailureRecorder {
    internal var pendingFailure: WorkerFailureContext? = null
        private set

    internal fun recordFailure(failure: WorkerFailureContext) {
        pendingFailure = failure
    }

    fun recordFailure(
        errorType: OperationErrorType,
        boundedMessage: String,
        throwable: Throwable? = null,
    ) {
        pendingFailure = WorkerFailureContext(errorType, boundedMessage, throwable)
    }
}

/**
 * Shared `doWork()` template for ENC-834/ENC-842 workers: creates the
 * per-invocation [WorkerFailureRecorder], delegates to [runWork], then
 * emits exactly one operation outcome through
 * [WorkerOperationTelemetry.emitForResult] before returning the result.
 * Subclasses supply only their operation identity and fallback labels.
 *
 * `CancellationException` thrown by [runWork] propagates before
 * emission, emitting nothing (WorkManager cancellation) — unchanged
 * from the per-worker wrappers this replaces.
 */
abstract class TelemetryCoroutineWorker(
    context: Context,
    params: WorkerParameters,
    private val telemetryEventPort: TelemetryEventPort,
    private val workerLogger: LoggingPort,
    private val workerClock: Clock,
) : CoroutineWorker(context, params) {
    protected abstract val telemetryOperationName: String

    protected abstract val telemetryTag: String

    protected abstract val telemetryRetryFallbackMessage: String

    protected abstract val telemetryFailureFallbackMessage: String

    final override suspend fun doWork(): Result {
        val recorder = WorkerFailureRecorder()
        val startedMs = workerClock.currentTimeMillis()
        val result = runWork(recorder)
        // The Result subclasses are restricted to the androidx.work library
        // group, so classification uses factory equality: Retry.equals matches
        // any Retry, and Success/Failure equals compare class plus outputData,
        // so rebuilding with the same outputData is exact.
        val resultKind = when {
            result == ListenableWorker.Result.retry() -> WorkerResultKind.RETRY
            result == ListenableWorker.Result.success(result.outputData) -> WorkerResultKind.SUCCESS
            else -> WorkerResultKind.FAILURE
        }
        WorkerOperationTelemetry.emitForResult(
            telemetryEventPort = telemetryEventPort,
            logger = workerLogger,
            tag = telemetryTag,
            operationName = telemetryOperationName,
            resultKind = resultKind,
            startedMs = startedMs,
            nowMs = workerClock.currentTimeMillis(),
            retryAttempt = runAttemptCount,
            pendingFailure = recorder.pendingFailure,
            retryFallbackMessage = telemetryRetryFallbackMessage,
            failureFallbackMessage = telemetryFailureFallbackMessage,
        )
        return result
    }

    protected abstract suspend fun runWork(recorder: WorkerFailureRecorder): Result
}
