package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.port.download.DownloadSpeedTrackerPort
import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.application.usecase.download.InitializeFileProgressUseCase
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.DownloadState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ModelDownloadOrchestratorImpl
    @Inject
    constructor(
        private val sessionManager: DownloadSessionManager,
        private val deviceEnvironmentRepository: DeviceEnvironmentPort,
        private val workScheduler: DownloadWorkScheduler,
        private val logger: LoggingPort,
        override val speedTracker: DownloadSpeedTrackerPort,
        private val emitter: DownloadExpectedFailureEmitter,
    ) : ModelDownloadOrchestratorPort {
        companion object {
            private const val TRACE_THROTTLE_MS = 5000L

            /**
             * Orchestrator-layer operation name (ENC-1187): distinct from
             * the worker-level `model.download` so per-layer outcome
             * counts stay separable. Every site below fires before any
             * work enqueues, so no worker outcome can fire for the same
             * failure.
             */
            const val OPERATION_NAME = "model.download.orchestrator"
        }

        private val _snackbarMessages = Channel<String>(Channel.BUFFERED)
        override val snackbarMessages = _snackbarMessages.receiveAsFlow()

        private val _downloadState = MutableStateFlow(DownloadState(status = DownloadStatus.CHECKING))
        override val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

        private val stateManager = DownloadStateManager(_downloadState)

        // Stateless use case (no-arg @Inject constructor): constructed
        // internally like the delegate/state manager above, keeping the
        // DI surface to stateful ports and collaborators (ENC-1187).
        private val initializeFileProgress = InitializeFileProgressUseCase()

        private val delegate =
            ModelDownloadOrchestratorImplDelegate(
                logger = logger,
                workScheduler = workScheduler,
                stateManager = stateManager,
                emitter = emitter,
            )

        private var lastTraceTimeMs = 0L

        // Cached startup result from InitializeModelsUseCase
        private var startupModelsResult: DownloadModelsResult? = null

        private var requestedWifiOnly: Boolean = true

        /**
         * Initialize the orchestrator with a pre-computed result from startup model check.
         * This avoids duplicate scanning when called from InitializeModelsUseCase.
         */
        override fun initializeWithStartupResult(result: DownloadModelsResult) {
            // Drop failed/succeeded chains from a previous session so the download screen does not
            // inherit a stale finalize error (e.g. QNN zip missing) before a new session starts.
            workScheduler.cancel()
            sessionManager.clearSession()
            stateManager.updateState {
                copy(
                    status = DownloadStatus.CHECKING,
                    errorMessage = null,
                    currentDownloads = emptyList(),
                    overallProgress = 0f,
                    modelsComplete = 0,
                    modelsTotal = 0,
                    postProcessProgress = null,
                )
            }

            startupModelsResult = result

            val modelsCount = result.modelsToDownload.size
            logger.info(MODEL_DOWNLOAD_ORCHESTRATOR_TAG, "Orchestrator initialized from startup result ($modelsCount models to download)")

            val scan = result.scanResult

            if (scan.directoryError) {
                stateManager.updateState {
                    copy(status = DownloadStatus.ERROR, errorMessage = "Failed to create models directory")
                }
                // Non-suspend surface (ENC-1187): emission rides the
                // emitter's application scope. No work enqueues on this
                // path, so no worker outcome can fire for this failure.
                emitter.emitExpectedFailureAsync(
                    tag = MODEL_DOWNLOAD_ORCHESTRATOR_TAG,
                    operationName = OPERATION_NAME,
                    errorType = OperationErrorType.INSUFFICIENT_STORAGE,
                    boundedMessage = "models_directory_create_failed",
                )
                return
            }

            if (result.modelsToDownload.isEmpty()) {
                stateManager.updateStatus(DownloadStatus.READY)
            } else {
                val initResult = initializeFileProgress(scan, result.allModels, _downloadState.value.currentDownloads, result.utilityAssets)
                stateManager.applyProgressInit(initResult)
                stateManager.updateStatus(DownloadStatus.IDLE)
            }
        }

        override suspend fun startDownloads(wifiOnly: Boolean): Boolean {
            val result =
                startupModelsResult
                    ?: throw IllegalStateException("initializeWithStartupResult() was never called")

            return startDownloads(result, wifiOnly)
        }

        /**
         * Start downloads using pre-computed models result from checkModels.
         * This avoids duplicate scanning.
         */
        override suspend fun startDownloads(
            modelsResult: DownloadModelsResult,
            wifiOnly: Boolean,
        ): Boolean {
            // Refresh the cached startup result so subsequent resume/retry/mobile-data
            // calls use the latest filtered set rather than the unfiltered startup snapshot.
            // Without this, API onboarding would re-enqueue suppressed local LLMs on resume.
            startupModelsResult = modelsResult

            val sessionId = sessionManager.createNewSession()
            logger.debug(MODEL_DOWNLOAD_ORCHESTRATOR_TAG, "Starting download session with pre-computed result: $sessionId")

            val modelsToDownload = modelsResult.modelsToDownload
            val scan = modelsResult.scanResult

            if (modelsToDownload.isEmpty()) {
                logger.info(MODEL_DOWNLOAD_ORCHESTRATOR_TAG, "No models to download - returning READY")
                stateManager.updateStatus(DownloadStatus.READY)
                return true
            }

            // Check storage availability (hard block — can't download without space).
            // WiFi gating is handled by WorkManager's UNMETERED constraint, not a pre-check.
            // The pre-check caused a race condition where ConnectivityManager hadn't
            // updated WiFi state during app startup, blocking downloads that should start.
            if (!deviceEnvironmentRepository.hasRequiredStorage()) {
                val errorMsg = ModelConfig.INSUFFICIENT_STORAGE_MESSAGE
                logger.info(MODEL_DOWNLOAD_ORCHESTRATOR_TAG, "Validation failed - $errorMsg")
                val initResult =
                    initializeFileProgress(
                        scan,
                        modelsResult.allModels,
                        _downloadState.value.currentDownloads,
                        modelsResult.utilityAssets,
                    )
                stateManager.applyProgressInit(initResult)
                stateManager.updateState { copy(status = DownloadStatus.ERROR, errorMessage = errorMsg) }
                emitter.emitExpectedFailure(
                    tag = MODEL_DOWNLOAD_ORCHESTRATOR_TAG,
                    operationName = OPERATION_NAME,
                    errorType = OperationErrorType.INSUFFICIENT_STORAGE,
                    boundedMessage = "insufficient_storage",
                )
                return false
            }

            requestedWifiOnly = wifiOnly
            logger.info(MODEL_DOWNLOAD_ORCHESTRATOR_TAG, "Starting downloads for ${modelsToDownload.size} models (wifiOnly=$wifiOnly)")
            speedTracker.clearAll()

            val initResult =
                initializeFileProgress(
                    scan,
                    modelsResult.allModels,
                    _downloadState.value.currentDownloads,
                    modelsResult.utilityAssets,
                )
            stateManager.applyProgressInit(initResult)

            val assetsToEnqueue =
                (modelsResult.allModels.values + modelsResult.utilityAssets).filter { asset ->
                    modelsToDownload.any { candidate -> candidate.matchesPhysicalAsset(asset) }
                }
            val localZipShas = scan.localZipInstallModels.mapTo(mutableSetOf()) { it.metadata.sha256 }
            return delegate.dispatchDownloadOrLocalInstall(
                assetsToEnqueue = assetsToEnqueue,
                localZipShas = localZipShas,
                sessionId = sessionId,
                wifiOnly = wifiOnly,
            )
        }

        override suspend fun updateFromProgressUpdate(update: DownloadProgressUpdate) {
            val now = System.currentTimeMillis()
            val shouldTrace = (now - lastTraceTimeMs) >= TRACE_THROTTLE_MS

            if (shouldTrace) {
                logger.debug(MODEL_DOWNLOAD_ORCHESTRATOR_TAG, "[TRACE] updateFromProgressUpdate: status=${update.status}")
                lastTraceTimeMs = now
                update.currentDownloads?.forEach { dl ->
                    logger.debug(
                        MODEL_DOWNLOAD_ORCHESTRATOR_TAG,
                        "[TRACE] File: ${dl.filename}, bytes=${dl.bytesDownloaded}/${dl.totalBytes}, status=${dl.status}",
                    )
                }
            }

            if (update.clearSession) {
                sessionManager.clearSession()
            }
            stateManager.applyProgressUpdate(update)
        }

        override fun pauseDownloads() {
            logger.info(MODEL_DOWNLOAD_ORCHESTRATOR_TAG, "Pausing downloads")
            workScheduler.cancel()
            stateManager.updateStatus(DownloadStatus.PAUSED)
        }

        override suspend fun resumeDownloads() {
            logger.info(MODEL_DOWNLOAD_ORCHESTRATOR_TAG, "Resuming downloads (wifiOnly=$requestedWifiOnly)")
            startDownloads(wifiOnly = requestedWifiOnly)
        }

        override suspend fun cancelDownloads() {
            logger.info(MODEL_DOWNLOAD_ORCHESTRATOR_TAG, "Cancelling downloads and cleaning up")
            workScheduler.cancel()
            workScheduler.cleanupTempFiles()
            speedTracker.clearAll()
            stateManager.updateState {
                copy(
                    status = DownloadStatus.IDLE,
                    currentDownloads = emptyList(),
                    overallProgress = 0f,
                    modelsComplete = 0,
                )
            }
        }

        override suspend fun retryFailed() {
            // If startupModelsResult is null (edge case), set error and return
            // This can happen if the download screen was opened without proper initialization
            if (startupModelsResult == null) {
                logger.warning(MODEL_DOWNLOAD_ORCHESTRATOR_TAG, "retryFailed called but startupModelsResult is null - setting error state")
                stateManager.updateState {
                    copy(status = DownloadStatus.ERROR, errorMessage = "Download state lost. Please restart the app.")
                }
                emitter.emitExpectedFailure(
                    tag = MODEL_DOWNLOAD_ORCHESTRATOR_TAG,
                    operationName = OPERATION_NAME,
                    errorType = OperationErrorType.RESOURCE_NOT_FOUND,
                    boundedMessage = "download_state_lost",
                )
                return
            }
            startDownloads(wifiOnly = requestedWifiOnly)
        }

        override suspend fun downloadOnMobileData() {
            requestedWifiOnly = false
            stateManager.updateState { copy(waitingForUnmeteredNetwork = false) }
            // If startupModelsResult is null (edge case), set error and return
            if (startupModelsResult == null) {
                logger.warning(
                    MODEL_DOWNLOAD_ORCHESTRATOR_TAG,
                    "downloadOnMobileData called but startupModelsResult is null - setting error state",
                )
                stateManager.updateState {
                    copy(status = DownloadStatus.ERROR, errorMessage = "Download state lost. Please restart the app.")
                }
                emitter.emitExpectedFailure(
                    tag = MODEL_DOWNLOAD_ORCHESTRATOR_TAG,
                    operationName = OPERATION_NAME,
                    errorType = OperationErrorType.RESOURCE_NOT_FOUND,
                    boundedMessage = "download_state_lost",
                )
                return
            }
            startDownloads(wifiOnly = false)
        }

        override fun setError(message: String) {
            stateManager.updateState { copy(status = DownloadStatus.ERROR, errorMessage = message) }
            // Generic ERROR entry (ENC-1187): the caller message is
            // display copy and never becomes the outcome message; the
            // bounded token is fixed and the taxonomy classifies the
            // message text through the download mapper. Non-suspend
            // surface: emission rides the emitter's application scope.
            emitter.emitExpectedFailureAsync(
                tag = MODEL_DOWNLOAD_ORCHESTRATOR_TAG,
                operationName = OPERATION_NAME,
                errorType =
                    DownloadHttpErrors.operationErrorType(message)
                        .takeIf { it != OperationErrorType.UNKNOWN }
                        ?: OperationErrorType.HTTP_5XX,
                boundedMessage = "download_error",
            )
        }
    }
