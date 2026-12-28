package com.browntowndev.enclave.core.infrastructure.data.download
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.download.FinalizeDownloadUseCase
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

internal class DownloadFinalizeWorkerOutcomeDelegate(
    private val logger: LoggingPort,
    private val runAttemptCount: Int,
) {
    fun handleFinalizeOutcome(
        outcome: FinalizeDownloadUseCase.Outcome,
        recorder: WorkerFailureRecorder,
        sessionId: String,
        requestKindStr: String,
    ): WorkerRunResult =
        when (outcome) {
            FinalizeDownloadUseCase.Outcome.Success -> successResult(sessionId, requestKindStr)
            is FinalizeDownloadUseCase.Outcome.Retry -> {
                // Classify by the carried fetch cause (message
                // fallback) instead of a blanket UNKNOWN, so retry
                // telemetry distinguishes 5xx/timeout/offline (ENC-834).
                // The bounded message carries the worker retry token
                // plus the classified code (ENC-1187), never the code
                // alone or the raw outcome message.
                val errorType = outcomeErrorType(outcome.cause, outcome.message)
                recorder.recordFailure(
                    WorkerFailureContext(errorType, "finalize_retry;${errorType.code}", outcome.cause),
                )
                WorkerRunResult.retry()
            }
            is FinalizeDownloadUseCase.Outcome.Failure -> {
                val errorType = outcomeErrorType(outcome.cause, outcome.message)
                failWithError(
                    recorder,
                    outcome.message,
                    sessionId,
                    requestKindStr,
                    failure =
                        WorkerFailureContext(errorType, "finalize_failed;${errorType.code}", outcome.cause),
                )
            }
        }

    fun outcomeErrorType(
        cause: Throwable?,
        message: String,
    ): OperationErrorType =
        cause?.let { DownloadHttpErrors.operationErrorType(it) }
            ?: DownloadHttpErrors.operationErrorType(message)

    fun handleFinalizeException(
        e: Exception,
        recorder: WorkerFailureRecorder,
    ): WorkerRunResult {
        logger.error(DOWNLOAD_FINALIZE_TAG, "Finalization error: ${e.message}", e)
        val errorType = DownloadHttpErrors.operationErrorType(e)
        val failure = WorkerFailureContext.forAttempt(errorType, runAttemptCount, e)
        return if (runAttemptCount >= ModelConfig.MAX_RETRY_ATTEMPTS) {
            failWithError(
                recorder,
                "Finalization failed after ${runAttemptCount + 1} attempts: ${e.message}",
                failure = failure,
            )
        } else {
            recorder.recordFailure(failure)
            WorkerRunResult.retry()
        }
    }

    fun successResult(
        sessionId: String,
        requestKind: String,
    ): WorkerRunResult =
        WorkerRunResult.success(
            workDataOf(
                DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
            ),
        )

    fun failWithError(
        recorder: WorkerFailureRecorder,
        errorMessage: String,
        sessionId: String = "",
        requestKind: String = "",
        failure: WorkerFailureContext,
    ): WorkerRunResult {
        recorder.recordFailure(failure)
        return WorkerRunResult.failure(
            workDataOf(
                DownloadWorkKeys.KEY_ERROR_MESSAGE to errorMessage,
                DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
            ),
        )
    }
}
