package com.browntowndev.enclave.core.infrastructure.data.download

import android.content.Context
import androidx.annotation.Keep
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.download.DownloadModelFilesUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File

/**
 * WorkManager worker for downloading model files (ENC-521 thin adapter).
 * Owns foreground promotion, input parsing, progress tracking/reporting,
 * and Result mapping; per-file download orchestration lives in
 * [DownloadModelFilesUseCase]. SHA-256 integrity validation happens
 * during streaming download in the downloader adapter.
 */
@Keep
@HiltWorker
class ModelDownloadWorker
    // ENC-943 (LongParameterList, 8 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val logger: LoggingPort,
        private val notificationManager: DownloadNotificationManager,
        private val progressTracker: DownloadProgressTracker,
        private val downloadModelFilesUseCase: DownloadModelFilesUseCase,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, params, emitOperationOutcomeUseCase, logger, clock) {
        private val delegate: ModelDownloadWorkerDelegate =
            ModelDownloadWorkerDelegate(
                logger = logger,
                notificationManager = notificationManager,
                progressTracker = progressTracker,
                outcomeDelegateProvider = { outcomeDelegate },
                applicationContext = applicationContext,
                id = id,
                setProgress = { setProgress(it) },
                setForegroundAsync = { setForegroundAsync(it) },
            )
        private val outcomeDelegate: ModelDownloadWorkerOutcomeDelegate =
            ModelDownloadWorkerOutcomeDelegate(
                logger = logger,
                notificationManager = notificationManager,
                progressTracker = progressTracker,
                downloadModelFilesUseCase = downloadModelFilesUseCase,
                delegate = delegate,
                runAttemptCount = runAttemptCount,
                inputData = inputData,
                applicationContext = applicationContext,
                id = id,
                setForeground = { setForeground(it) },
            )

        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = MODEL_DOWNLOAD_WORKER_TAG

        override val telemetryRetryFallbackMessage: String = "download_retry"

        override val telemetryFailureFallbackMessage: String = "download_failed"

        companion object {
            const val OPERATION_NAME = "model.download"

            // Worker stage constant (shared keys are in DownloadWorkKeys)
            const val STAGE_DOWNLOAD = DownloadWorkKeys.STAGE_DOWNLOAD

            // ENC-782: singleton Json (identical config to the former
            // per-invocation allocation in parseDownloadSpecs).
        }

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            outcomeDelegate.promoteToForegroundOrRetry(recorder)?.let { return it }

            val requestKind = inputData.getString(DownloadWorkKeys.KEY_REQUEST_KIND) ?: ""
            val sessionId =
                inputData.getString(DownloadWorkKeys.KEY_SESSION_ID)
                    ?: return outcomeDelegate.failWithError(
                        recorder,
                        "Missing required input: ${DownloadWorkKeys.KEY_SESSION_ID}",
                    )
            val targetModelId = inputData.getString(DownloadWorkKeys.KEY_TARGET_MODEL_ID)

            val specs = outcomeDelegate.parseDownloadSpecs() ?: return outcomeDelegate.noSpecsFailure(recorder)

            if (specs.isEmpty()) {
                logger.warning(MODEL_DOWNLOAD_WORKER_TAG, "No valid file specs to download")
                return outcomeDelegate.downloadSuccessResult(
                    sessionId = sessionId,
                    requestKind = requestKind,
                    targetModelId = targetModelId,
                    downloadedShasJson = "[]",
                )
            }

            val uniqueSpecs = specs.distinctBy { it.sha256 }
            val runContext =
                DownloadRunContext(
                    sessionId = sessionId,
                    requestKind = requestKind,
                    targetModelId = targetModelId,
                    uniqueSpecs = uniqueSpecs,
                )
            logger.info(
                MODEL_DOWNLOAD_WORKER_TAG,
                "Starting download of ${uniqueSpecs.size} unique file specs: ${uniqueSpecs.joinToString { it.remoteFileName }}",
            )

            progressTracker.initialize(
                sessionId = sessionId,
                specs = uniqueSpecs,
                preserveFailedStates = runAttemptCount > 0,
            )

            val targetDir = File(applicationContext.getExternalFilesDir(null), ModelConfig.MODELS_DIR)
            if (!targetDir.exists()) targetDir.mkdirs()

            val preservedFailures = delegate.preservedFailures()

            return delegate.runDownloadWithProgress(
                recorder = recorder,
                runContext = runContext,
                targetDir = targetDir,
                preservedFailures = preservedFailures,
            )
        }
    }
