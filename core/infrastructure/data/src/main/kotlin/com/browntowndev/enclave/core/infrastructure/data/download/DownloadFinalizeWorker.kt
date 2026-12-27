package com.browntowndev.enclave.core.infrastructure.data.download

import android.content.Context
import androidx.annotation.Keep
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.download.FinalizeDownloadUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * Thin driving adapter (ENC-521): foreground promotion, input parsing,
 * extraction-progress reporting, and Result mapping. Finalization
 * workflow lives in [FinalizeDownloadUseCase].
 */
@Keep
@HiltWorker
class DownloadFinalizeWorker
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted workerParams: WorkerParameters,
        private val finalizeDownloadUseCase: FinalizeDownloadUseCase,
        private val notificationManager: DownloadNotificationManager,
        private val logger: LoggingPort,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, workerParams, emitOperationOutcomeUseCase, logger, clock) {
        private val progressDelegate =
            DownloadFinalizeWorkerProgressDelegate(
                notificationManager = notificationManager,
                applicationContext = applicationContext,
                id = id,
                setProgress = { setProgress(it) },
                setForegroundAsync = { setForegroundAsync(it) },
            )
        private val outcomeDelegate =
            DownloadFinalizeWorkerOutcomeDelegate(
                logger = logger,
                runAttemptCount = runAttemptCount,
            )
        private val delegate =
            DownloadFinalizeWorkerDelegate(
                notificationManager = notificationManager,
                logger = logger,
                outcomeDelegate = outcomeDelegate,
                applicationContext = applicationContext,
                id = id,
                inputData = inputData,
                setForeground = { setForeground(it) },
            )

        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = DOWNLOAD_FINALIZE_TAG

        override val telemetryRetryFallbackMessage: String = "finalize_retry"

        override val telemetryFailureFallbackMessage: String = "finalize_failed"

        companion object {
            const val OPERATION_NAME = "model.finalize"
            const val REQUEST_INITIALIZE = "INITIALIZE_MODELS"
            const val REQUEST_RESTORE = "RESTORE_SOFT_DELETED_MODEL"
        }

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            delegate.promoteToForeground(recorder)?.let { return it }

            return try {
                suspendRunCatching {
                    setProgress(
                        workDataOf(
                            DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
                        ),
                    )
                }

                val inputs =
                    when (val parsed = delegate.parseFinalizeInputs(recorder)) {
                        is FinalizeInputParse.Ready -> parsed.inputs
                        is FinalizeInputParse.Failed -> return parsed.result
                    }

                logger.info(
                    DOWNLOAD_FINALIZE_TAG,
                    "Finalizing download: sessionId=${inputs.sessionId}, requestKind=${inputs.requestKindStr}, " +
                        "shas=${inputs.downloadedShas.size}, localOnly=${inputs.localOnly}",
                )

                val outcome =
                    finalizeDownloadUseCase(
                        requestKind = inputs.requestKind,
                        downloadedShas = inputs.downloadedShas,
                        targetModelId = inputs.targetModelId,
                        modelsDir = inputs.modelsDir,
                        runAttemptCount = runAttemptCount,
                        catalogSource = inputs.catalogSource,
                        onInstallProgress = { displayName, bytesExtracted, totalBytes ->
                            progressDelegate.updateInstallProgress(displayName, bytesExtracted, totalBytes)
                        },
                    )
                outcomeDelegate.handleFinalizeOutcome(
                    outcome = outcome,
                    recorder = recorder,
                    sessionId = inputs.sessionId,
                    requestKindStr = inputs.requestKindStr,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                outcomeDelegate.handleFinalizeException(e, recorder)
            }
        }
    }
