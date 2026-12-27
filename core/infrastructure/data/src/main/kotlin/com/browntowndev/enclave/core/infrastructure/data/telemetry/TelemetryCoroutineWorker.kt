package com.browntowndev.enclave.core.infrastructure.data.telemetry

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock

/**
 * App-owned outcome returned by [TelemetryCoroutineWorker.runWork] so
 * telemetry can classify success, retry, and failure without inspecting
 * WorkManager's library-group-restricted `ListenableWorker.Result` subclasses.
 */
sealed class WorkerRunResult {
    internal abstract val kind: WorkerResultKind

    internal abstract fun toWorkManagerResult(): ListenableWorker.Result

    /** Work finished successfully with optional [data]. */
    data class Success(
        val data: Data = Data.EMPTY,
    ) : WorkerRunResult() {
        override val kind: WorkerResultKind = WorkerResultKind.SUCCESS

        override fun toWorkManagerResult(): ListenableWorker.Result =
            if (data == Data.EMPTY) {
                ListenableWorker.Result.success()
            } else {
                ListenableWorker.Result.success(data)
            }
    }

    /** Work encountered a transient failure and should be retried. */
    data object Retry : WorkerRunResult() {
        override val kind: WorkerResultKind = WorkerResultKind.RETRY

        override fun toWorkManagerResult(): ListenableWorker.Result = ListenableWorker.Result.retry()
    }

    /** Work failed terminally with optional [data]. */
    data class Failure(
        val data: Data = Data.EMPTY,
    ) : WorkerRunResult() {
        override val kind: WorkerResultKind = WorkerResultKind.FAILURE

        override fun toWorkManagerResult(): ListenableWorker.Result =
            if (data == Data.EMPTY) {
                ListenableWorker.Result.failure()
            } else {
                ListenableWorker.Result.failure(data)
            }
    }

    companion object {
        fun success(): WorkerRunResult = Success()

        fun success(outputData: Data): WorkerRunResult = Success(outputData)

        fun retry(): WorkerRunResult = Retry

        fun failure(): WorkerRunResult = Failure()

        fun failure(outputData: Data): WorkerRunResult = Failure(outputData)
    }
}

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
    private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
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
        val runResult = runWork(recorder)
        WorkerOperationTelemetry.emitForResult(
            emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
            logger = workerLogger,
            tag = telemetryTag,
            operationName = telemetryOperationName,
            resultKind = runResult.kind,
            startedMs = startedMs,
            nowMs = workerClock.currentTimeMillis(),
            retryAttempt = runAttemptCount,
            pendingFailure = recorder.pendingFailure,
            retryFallbackMessage = telemetryRetryFallbackMessage,
            failureFallbackMessage = telemetryFailureFallbackMessage,
        )
        return runResult.toWorkManagerResult()
    }

    protected abstract suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult
}
