package com.browntowndev.enclave.core.infrastructure.data.download

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import androidx.annotation.Keep
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.download.FinalizeDownloadUseCase
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.formatBytes
import com.browntowndev.enclave.domain.util.suspendRunCatching
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Thin driving adapter (ENC-521): foreground promotion, input parsing,
 * extraction-progress reporting, and Result mapping. Finalization
 * workflow lives in [FinalizeDownloadUseCase].
 */
@Keep
@HiltWorker
class DownloadFinalizeWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted workerParams: WorkerParameters,
        private val finalizeDownloadUseCase: FinalizeDownloadUseCase,
        private val notificationManager: DownloadNotificationManager,
        private val logger: LoggingPort,
        private val telemetryEventPort: TelemetryEventPort,
        private val clock: Clock,
    ) : CoroutineWorker(context, workerParams) {
        companion object {
            private const val TAG = "DownloadFinalizeWorker"
            const val OPERATION_NAME = "model.finalize"
            private const val NOTIFICATION_TITLE = "Installing Models"
            private const val NOTIFICATION_UPDATE_INTERVAL_MS = 500L

            // Request kinds (matching domain model)
            const val REQUEST_INITIALIZE = "INITIALIZE_MODELS"
            const val REQUEST_RESTORE = "RESTORE_SOFT_DELETED_MODEL"
        }

        private var lastNotificationUpdateMs = 0L

        /**
         * Failure context captured at a failure site inside [runWork] and
         * consumed once by this wrapper (ENC-834). Reset on every
         * invocation so a re-run on the same instance cannot emit stale
         * or duplicate outcomes.
         */
        private var pendingFailure: DownloadFailureContext? = null

        /**
         * Worker-boundary emission wrapper (ENC-834): delegates to
         * [runWork], then emits exactly one [OperationOutcome] for the
         * invocation. Success emits SUCCESS; `Result.retry()` emits an
         * EXPECTED failure (never an exceptional record);
         * `Result.failure` emits an EXCEPTIONAL terminal failure and
         * records it exactly once via `recordExceptionalFailure`.
         * `CancellationException` propagates out of [runWork] and emits
         * nothing (WorkManager cancellation). No consent gating here:
         * the telemetry repository drops at persist while opted out
         * (ENC-672), same as inference outcome paths.
         */
        override suspend fun doWork(): Result {
            pendingFailure = null
            val startedMs = clock.currentTimeMillis()
            val result = runWork()
            emitOutcomeFor(result, startedMs)
            return result
        }

        private suspend fun runWork(): Result {
            try {
                notificationManager.createNotificationChannel()
                val cancelIntent =
                    WorkManager
                        .getInstance(applicationContext)
                        .createCancelPendingIntent(id)
                setForeground(
                    notificationManager.createForegroundInfo(
                        cancelPendingIntent = cancelIntent,
                        title = NOTIFICATION_TITLE,
                    ),
                )
            } catch (e: ForegroundServiceStartNotAllowedException) {
                logger.warning(TAG, "Foreground not allowed (app not in foreground), returning retry: ${e.message}")
                recordFailure(DownloadHttpErrors.operationErrorType(e), "foreground_not_allowed", e)
                return Result.retry()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning(TAG, "Failed to promote finalize worker to foreground: ${e.message}")
            }

            return try {
                suspendRunCatching {
                    setProgress(
                        workDataOf(
                            DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
                        ),
                    )
                }

                val sessionId =
                    inputData.getString(DownloadWorkKeys.KEY_SESSION_ID)
                        ?: return failWithError(
                            "Missing required input: ${DownloadWorkKeys.KEY_SESSION_ID}",
                            failure = DownloadFailureContext(OperationErrorType.VALIDATION_FAILED, "missing_session_id"),
                        )

                val requestKindStr =
                    inputData.getString(DownloadWorkKeys.KEY_REQUEST_KIND)
                        ?: return failWithError(
                            "Missing required input: ${DownloadWorkKeys.KEY_REQUEST_KIND}",
                            sessionId,
                            "",
                            failure = DownloadFailureContext(OperationErrorType.VALIDATION_FAILED, "missing_request_kind"),
                        )

                val requestKind =
                    when (requestKindStr) {
                        REQUEST_INITIALIZE -> FinalizeDownloadUseCase.RequestKind.INITIALIZE
                        REQUEST_RESTORE -> FinalizeDownloadUseCase.RequestKind.RESTORE
                        else ->
                            return failWithError(
                                "Unknown request kind: $requestKindStr",
                                sessionId,
                                requestKindStr,
                                failure =
                                    DownloadFailureContext(
                                        OperationErrorType.VALIDATION_FAILED,
                                        "unknown_request_kind",
                                    ),
                            )
                    }

                val downloadedShasJson = inputData.getString(DownloadWorkKeys.KEY_DOWNLOADED_SHAS) ?: "[]"
                val downloadedShas = parseShas(downloadedShasJson)
                val targetModelId =
                    inputData.getString(DownloadWorkKeys.KEY_TARGET_MODEL_ID)?.let { LocalModelId(it) }

                logger.info(TAG, "Finalizing download: sessionId=$sessionId, requestKind=$requestKindStr, shas=${downloadedShas.size}")

                val modelsDirPath =
                    File(applicationContext.getExternalFilesDir(null), ModelConfig.MODELS_DIR).absolutePath

                when (
                    val outcome =
                        finalizeDownloadUseCase(
                            requestKind = requestKind,
                            downloadedShas = downloadedShas,
                            targetModelId = targetModelId,
                            modelsDirPath = modelsDirPath,
                            runAttemptCount = runAttemptCount,
                            onInstallProgress = { displayName, bytesExtracted, totalBytes ->
                                updateInstallProgress(displayName, bytesExtracted, totalBytes)
                            },
                        )
                ) {
                    FinalizeDownloadUseCase.Outcome.Success -> successResult(sessionId, requestKindStr)
                    FinalizeDownloadUseCase.Outcome.Retry -> {
                        recordFailure(OperationErrorType.UNKNOWN, "remote_config_fetch_failed")
                        Result.retry()
                    }
                    is FinalizeDownloadUseCase.Outcome.Failure -> {
                        val errorType = DownloadHttpErrors.operationErrorType(outcome.message)
                        failWithError(
                            outcome.message,
                            sessionId,
                            requestKindStr,
                            failure = DownloadFailureContext(errorType, errorType.code),
                        )
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error(TAG, "Finalization error: ${e.message}", e)
                val errorType = DownloadHttpErrors.operationErrorType(e)
                val failure =
                    DownloadFailureContext(errorType, "${errorType.code} after ${runAttemptCount + 1} attempts", e)
                if (runAttemptCount >= ModelConfig.MAX_RETRY_ATTEMPTS) {
                    failWithError(
                        "Finalization failed after ${runAttemptCount + 1} attempts: ${e.message}",
                        failure = failure,
                    )
                } else {
                    recordFailure(failure)
                    Result.retry()
                }
            }
        }

        private fun successResult(
            sessionId: String,
            requestKind: String,
        ): Result =
            Result.success(
                workDataOf(
                    DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                    DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                    DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
                ),
            )

        private suspend fun updateInstallProgress(
            displayName: String,
            bytesExtracted: Long,
            totalBytes: Long,
        ) {
            suspendRunCatching {
                setProgress(
                    workDataOf(
                        DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
                        com.browntowndev.enclave.domain.model.download.DownloadKey.POST_PROCESS_BYTES.key to bytesExtracted,
                        com.browntowndev.enclave.domain.model.download.DownloadKey.POST_PROCESS_TOTAL.key to totalBytes,
                    ),
                )
            }
            updateExtractionNotification(displayName, bytesExtracted, totalBytes)
        }

        private fun updateExtractionNotification(
            displayName: String,
            bytesExtracted: Long,
            totalBytes: Long,
        ) {
            val now = System.currentTimeMillis()
            val isComplete = totalBytes > 0 && bytesExtracted >= totalBytes
            if (!isComplete && now - lastNotificationUpdateMs < NOTIFICATION_UPDATE_INTERVAL_MS) return
            lastNotificationUpdateMs = now
            runCatching {
                val cancelIntent =
                    WorkManager
                        .getInstance(applicationContext)
                        .createCancelPendingIntent(id)
                val progress =
                    if (totalBytes > 0) {
                        (bytesExtracted.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                setForegroundAsync(
                    notificationManager.createForegroundInfoForProgress(
                        progress = progress,
                        currentFile = "Unzipping $displayName",
                        subText = "${formatBytes(bytesExtracted)} / ${formatBytes(totalBytes)}",
                        cancelPendingIntent = cancelIntent,
                        title = NOTIFICATION_TITLE,
                    ),
                )
            }
        }

        private fun parseShas(json: String): List<String> =
            try {
                Json.decodeFromString(json)
            } catch (e: Exception) {
                logger.warning(TAG, "Failed to parse SHAs JSON: ${e.message}")
                emptyList()
            }

        private fun failWithError(
            errorMessage: String,
            sessionId: String = "",
            requestKind: String = "",
            failure: DownloadFailureContext? = null,
        ): Result {
            if (failure != null) recordFailure(failure)
            return Result.failure(
                workDataOf(
                    DownloadWorkKeys.KEY_ERROR_MESSAGE to errorMessage,
                    DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                    DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                    DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
                ),
            )
        }

        private fun recordFailure(
            errorType: OperationErrorType,
            boundedMessage: String,
            throwable: Throwable? = null,
        ) {
            recordFailure(DownloadFailureContext(errorType, boundedMessage, throwable))
        }

        private fun recordFailure(failure: DownloadFailureContext) {
            pendingFailure = failure
        }

        private suspend fun emitOutcomeFor(
            result: Result,
            startedMs: Long,
        ) {
            val nowMs = clock.currentTimeMillis()
            val latencyMs = (nowMs - startedMs).coerceAtLeast(0L)
            val outcome =
                when (result) {
                    is Result.Success ->
                        OperationOutcome(
                            eventId = UUID.randomUUID().toString(),
                            timestampMs = nowMs,
                            operationName = OPERATION_NAME,
                            outcome = OperationOutcomeKind.SUCCESS,
                            latencyMs = latencyMs,
                            retryAttempt = runAttemptCount,
                        )
                    is Result.Retry -> {
                        val failure =
                            pendingFailure
                                ?: DownloadFailureContext(OperationErrorType.UNKNOWN, "finalize_retry")
                        OperationOutcome(
                            eventId = UUID.randomUUID().toString(),
                            timestampMs = nowMs,
                            operationName = OPERATION_NAME,
                            outcome = OperationOutcomeKind.FAILURE,
                            failureClass = FailureClassification.EXPECTED,
                            errorType = failure.errorType,
                            errorMessage = failure.boundedMessage,
                            latencyMs = latencyMs,
                            retryAttempt = runAttemptCount,
                            isTerminal = false,
                        )
                    }
                    else -> {
                        val failure =
                            pendingFailure
                                ?: DownloadFailureContext(OperationErrorType.UNKNOWN, "finalize_failed")
                        OperationOutcome(
                            eventId = UUID.randomUUID().toString(),
                            timestampMs = nowMs,
                            operationName = OPERATION_NAME,
                            outcome = OperationOutcomeKind.FAILURE,
                            failureClass = FailureClassification.EXCEPTIONAL,
                            errorType = failure.errorType,
                            errorMessage = failure.boundedMessage,
                            latencyMs = latencyMs,
                            retryAttempt = runAttemptCount,
                            isTerminal = true,
                        )
                    }
                }
            val terminalThrowable =
                if (result is Result.Failure) {
                    pendingFailure?.throwable
                        ?: IllegalStateException(pendingFailure?.boundedMessage ?: "finalize_failed")
                } else {
                    null
                }
            DownloadWorkerTelemetry.emit(
                telemetryEventPort = telemetryEventPort,
                logger = logger,
                tag = TAG,
                outcome = outcome,
                terminalThrowable = terminalThrowable,
            )
        }
    }
