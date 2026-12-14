package com.browntowndev.enclave.feature.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.download.ParseDownloadProgressUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.DownloadWorkLifecycle
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel for the Model Download screen.
 *
 * Exposes download state and handles user actions like pause/resume/cancel.
 */
@HiltViewModel(assistedFactory = DownloadViewModel.Factory::class)
class DownloadViewModel
    @AssistedInject
    constructor(
        private val modelDownloadOrchestrator: ModelDownloadOrchestratorPort,
        private val observeDownloadWork: ObserveDownloadWorkUseCase,
        private val parseDownloadProgress: ParseDownloadProgressUseCase,
        private val errorHandler: ViewModelErrorHandler,
        private val loggingPort: LoggingPort,
        @Assisted private val modelsResult: DownloadModelsResult,
        @Assisted private val initialErrorMessage: String?,
        @Assisted private val autoStartDownloads: Boolean = true,
        @Assisted private val refreshDownloadPlan: DownloadPlanRefresher? = null,
    ) : ViewModel() {
        companion object {
            private const val TAG = "DownloadViewModel"
            private const val THROTTLE_MS = 5000L
        }

        private val utilityDisplayNameBySha256: Map<String, String> =
            modelsResult.utilityAssets
                .mapNotNull { asset ->
                    // Prefer the asset's own label: variant-substituted assets (e.g. the SD1.5
                    // CPU zip) carry a corrected name that the utilityType default would hide.
                    val name =
                        asset.metadata.displayName.takeIf { it.isNotBlank() }
                            ?: asset.metadata.utilityType?.displayName()
                    name?.let { asset.metadata.sha256 to it }
                }.toMap()

        @AssistedFactory
        interface Factory {
            fun create(
                modelsResult: DownloadModelsResult,
                initialErrorMessage: String? = null,
                autoStartDownloads: Boolean = true,
                refreshDownloadPlan: DownloadPlanRefresher? = null,
            ): DownloadViewModel
        }

        // UI model for displaying file progress with anthropomorphized names
        data class FileProgressUiModel(
            val filename: String,
            val sha256: String,
            val displayName: String,
            val bytesDownloaded: Long,
            val totalBytes: Long,
            val status: FileStatusUi,
            val speedMBs: Double? = null,
        ) {
            val progress: Float
                get() = if (totalBytes > 0) bytesDownloaded.toFloat() / totalBytes else 0f
        }

        // Convert FileProgress to UI model with display names from ModelRegistry
        internal fun FileProgress.toUiModel(): FileProgressUiModel {
            val displayName =
                if (modelTypes.isNotEmpty()) {
                    val names = modelTypes.map { it.displayName() }.distinct()
                    if (names.size == 1) {
                        names.first()
                    } else {
                        names.joinToString(" + ")
                    }
                } else {
                    utilityDisplayNameBySha256[sha256] ?: filename
                }
            return FileProgressUiModel(
                filename = filename,
                sha256 = sha256,
                displayName = displayName,
                bytesDownloaded = bytesDownloaded,
                totalBytes = totalBytes,
                status = status.toUi(),
                speedMBs = speedMBs,
            )
        }

        // Throttle tracking for verbose trace logging
        private var lastTraceLogTime = 0L

        // Foreground state tracking for race condition prevention
        // Set to true when the app moves to foreground (ON_RESUME lifecycle event)
        // This allows startDownloads() to know if it's safe to proceed
        @Volatile
        private var isInForeground = false

        // Flag to track pending download checks that were blocked due to not being in foreground
        private var hasPendingDownloadCheck = false

        // Job to track work observation coroutine - prevents concurrent collections
        private var workObservationJob: Job? = null

        // Tracks whether startDownloads() has already been called to prevent
        // duplicate enqueuing from both auto-start and UI-triggered paths
        @Volatile
        private var downloadsStarted = false

        // User preferences (folded into uiState, ENC-232)
        private val _wifiOnly = MutableStateFlow(true)

        val uiState: StateFlow<DownloadUiState> =
            combine(
                modelDownloadOrchestrator.downloadState,
                _wifiOnly,
            ) { state, wifiOnly ->
                DownloadUiState(
                    status = state.status.toUi(),
                    overallProgress = state.overallProgress,
                    modelsTotal = state.modelsTotal,
                    modelsComplete = state.modelsComplete,
                    estimatedTimeRemaining = state.estimatedTimeRemaining,
                    currentSpeedMBs = state.currentSpeedMBs,
                    errorMessage = state.errorMessage,
                    waitingForUnmeteredNetwork = state.waitingForUnmeteredNetwork,
                    postProcessProgress = state.postProcessProgress,
                    files = state.currentDownloads.map { it.toUiModel() },
                    wifiOnly = wifiOnly,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly, // Start collecting immediately for test compatibility
                initialValue = DownloadUiState(wifiOnly = true),
            )

        init {
            // The orchestrator was initialized once at cold start with the unfiltered
            // DownloadModelsResult (InitializeModelsUseCase -> initializeWithStartupResult).
            // Onboarding may have later filtered that result for API users (see
            // EnclaveNavGraph#filterDownloadModelsResultForApiOnboarding). Re-feed the
            // filtered result here so the orchestrator's cached startupModelsResult and
            // currentDownloads reflect the suppressed set — otherwise resume/retry/
            // downloadOnMobileData would fall back to the unfiltered cache and re-enqueue
            // local LLMs that the user's API choice was meant to skip, and the download
            // screen would keep showing those LLMs as QUEUED. This must run on every path
            // (including the error branch) so retry on an error screen also respects the
            // filter. Guard against cancelling in-flight work: only re-init before any
            // download has started.
            val currentStatus = modelDownloadOrchestrator.downloadState.value.status
            val downloadsInProgress =
                currentStatus == DownloadStatus.DOWNLOADING ||
                    currentStatus == DownloadStatus.FINALIZING ||
                    currentStatus == DownloadStatus.PAUSED
            if (!downloadsInProgress) {
                modelDownloadOrchestrator.initializeWithStartupResult(modelsResult)
            }

            // If there's an initial error from app initialization, set it and skip download logic
            // Don't try to download - let the user retry manually
            if (initialErrorMessage != null) {
                loggingPort.debug(TAG, "[TRACE] init: App initialization failed, setting error and skipping download")
                errorHandler.handleError(
                    ViewModelErrorRequest(
                        operationName = "model.download.init",
                        classification = FailureClassification.EXPECTED,
                        userMessage = initialErrorMessage,
                        cause = Exception(initialErrorMessage),
                        devMessage = "App initialization failed",
                    ),
                )
                modelDownloadOrchestrator.setError(initialErrorMessage)
            } else {
                viewModelScope.launch {
                    // Always observe work progress when on download screen
                    // This handles cases where checkModels() might have transient failures
                    // but downloads are triggered through other paths
                    observeWorkProgress()

                    // Only auto-start downloads if explicitly enabled
                    // This allows UI layer to control when downloads start (e.g., after permission confirmation)
                    val modelsToDownload = modelsResult.modelsToDownload
                    if (autoStartDownloads && modelsToDownload.isNotEmpty()) {
                        loggingPort.debug(TAG, "[TRACE] init: ${modelsToDownload.size} models to download (auto-start enabled)")
                        startDownloads()
                    } else if (modelsToDownload.isEmpty()) {
                        loggingPort.debug(TAG, "[TRACE] init: No models missing")
                    } else {
                        loggingPort.debug(
                            TAG,
                            "[TRACE] init: ${modelsToDownload.size} models to download (auto-start disabled, waiting for UI trigger)",
                        )
                    }
                }
            }
        }

        /**
         * Check and start downloads if needed.
         * Called after user grants notification permission — handles the case where
         * auto-start set downloadsStarted=true but the orchestrator hasn't progressed
         * past IDLE/CHECKING (e.g., due to a race condition during init).
         */
        fun checkModels() {
            loggingPort.debug(TAG, "Checking models...")
            viewModelScope.launch {
                val modelsToDownload = modelsResult.modelsToDownload
                if (modelsToDownload.isNotEmpty()) {
                    val currentStatus = modelDownloadOrchestrator.downloadState.value.status
                    // If downloads should have started but status is still IDLE/CHECKING,
                    // the init auto-start likely failed. Reset the guard and retry.
                    val isStalledStatus =
                        currentStatus != null &&
                            currentStatus != DownloadStatus.DOWNLOADING &&
                            currentStatus != DownloadStatus.PAUSED &&
                            currentStatus != DownloadStatus.WIFI_BLOCKED &&
                            currentStatus != DownloadStatus.ERROR
                    if (downloadsStarted && isStalledStatus) {
                        loggingPort.debug(TAG, "checkModels: downloadsStarted=true but status=$currentStatus, resetting guard")
                        downloadsStarted = false
                    }
                    loggingPort.debug(TAG, "${modelsToDownload.size} models missing, starting downloads")
                    // Start downloads
                    startDownloads()
                } else {
                    loggingPort.debug(TAG, "All models are ready")
                }
            }
        }

        /**
         * Called when a download check is requested but should wait for the app to be fully foregrounded.
         */
        fun schedulePendingDownloadCheck() {
            loggingPort.debug(TAG, "Scheduling pending download check for when app is foregrounded")
            hasPendingDownloadCheck = true
            // If already foregrounded, execute immediately
            if (isInForeground) {
                onAppForegrounded()
            }
        }

        /**
         * Start downloading models.
         * WorkManager handles ForegroundServiceStartNotAllowedException internally
         * by returning Result.retry(), so we no longer gate on foreground state.
         */
        fun startDownloads() {
            if (downloadsStarted) {
                loggingPort.debug(TAG, "startDownloads: already started, skipping duplicate call")
                return
            }
            downloadsStarted = true
            loggingPort.debug(TAG, "startDownloads called (wifiOnly=${_wifiOnly.value})")

            viewModelScope.launch {
                modelDownloadOrchestrator.startDownloads(modelsResult = modelsResult, wifiOnly = _wifiOnly.value)
                // Re-observe work progress after starting downloads
                // The work ID may have changed (KEEP_POLICY_REPLACE creates new work)
                observeWorkProgress()
            }
        }

        /**
         * Called when the app moves to foreground.
         * Retries pending download check if one was blocked.
         */
        fun onAppForegrounded() {
            loggingPort.debug(TAG, "App foregrounded")
            isInForeground = true
            // Re-trigger download check if there was a pending request
            if (hasPendingDownloadCheck) {
                hasPendingDownloadCheck = false
                viewModelScope.launch {
                    startDownloads()
                }
            }
        }

        /**
         * Called when the app moves to background.
         * Used to track foreground state for race condition prevention.
         */
        fun onAppBackgrounded() {
            loggingPort.debug(TAG, "App backgrounded")
            isInForeground = false
        }

        /**
         * Pause all downloads.
         */
        fun pauseDownloads() {
            loggingPort.info(TAG, "User action: pause downloads")
            downloadsStarted = false
            modelDownloadOrchestrator.pauseDownloads()
        }

        /**
         * Resume downloads.
         */
        fun resumeDownloads() {
            loggingPort.info(TAG, "User action: resume downloads")
            viewModelScope.launch {
                modelDownloadOrchestrator.resumeDownloads()
            }
        }

        /**
         * Cancel all downloads.
         */
        fun cancelDownloads() {
            loggingPort.info(TAG, "User action: cancel downloads")
            viewModelScope.launch {
                modelDownloadOrchestrator.cancelDownloads()
            }
        }

        /**
         * Retry failed downloads.
         */
        fun retryFailed() {
            loggingPort.info(TAG, "User action: retry failed downloads")
            downloadsStarted = false
            viewModelScope.launch {
                modelDownloadOrchestrator.pauseDownloads()
                refreshDownloadPlan?.refresh()
                modelDownloadOrchestrator.retryFailed()
                observeWorkProgress()
            }
        }

        /**
         * Override WiFi-only and download on mobile data.
         */
        fun downloadOnMobileData() {
            loggingPort.info(TAG, "User action: download on mobile data (override WiFi-only)")
            _wifiOnly.value = false
            downloadsStarted = false
            viewModelScope.launch {
                modelDownloadOrchestrator.downloadOnMobileData()
                observeWorkProgress()
            }
        }

        /**
         * Toggle WiFi-only preference.
         */
        fun setWifiOnly(enabled: Boolean) {
            loggingPort.debug(TAG, "User action: set WiFi-only to $enabled")
            _wifiOnly.value = enabled
        }

        private fun observeWorkProgress() {
            // Cancel any existing observation to prevent concurrent flow collections
            workObservationJob?.cancel()
            workObservationJob =
                viewModelScope.launch {
                    var previousState: DownloadWorkLifecycle? = null

                    // Subscribe directly to the chain-aware flow. No UUID polling needed —
                    // the observer's snapshot always reflects the active worker.
                    observeDownloadWork()
                        .collect { workInfo ->
                            if (workInfo == null) return@collect

                            val currentTime = System.currentTimeMillis()
                            val shouldLog = currentTime - lastTraceLogTime >= THROTTLE_MS

                            if (previousState != workInfo.lifecycle) {
                                loggingPort.debug(
                                    TAG,
                                    "[TRACE] observeWorkProgress: State changed " +
                                        "${previousState?.name ?: "NULL"} -> ${workInfo.lifecycle.name}",
                                )
                                previousState = workInfo.lifecycle
                            }

                            if (shouldLog) {
                                lastTraceLogTime = currentTime
                                val progress = workInfo.progressPercent
                                val totalBytes = workInfo.totalBytes
                                val downloadedBytes = workInfo.downloadedBytes
                                loggingPort.debug(
                                    TAG,
                                    "[TRACE] observeWorkProgress: FLOW EMITTED - state=${workInfo.lifecycle}, " +
                                        "id=${workInfo.id}, progress=$progress, totalBytes=$totalBytes, downloadedBytes=$downloadedBytes",
                                )
                            }

                            val currentDownloads = modelDownloadOrchestrator.downloadState.value.currentDownloads
                            val progressUpdate = parseDownloadProgress(currentDownloads)

                            if (progressUpdate != null) {
                                if (shouldLog) {
                                    loggingPort.debug(
                                        TAG,
                                        "[TRACE] observeWorkProgress: Calling updateFromProgressUpdate " +
                                            "with status=${progressUpdate.status}",
                                    )
                                }
                                modelDownloadOrchestrator.updateFromProgressUpdate(progressUpdate)
                            }
                        }
                }
        }
    }

/** Single presentation state for the download screen (ENC-232). */
data class DownloadUiState(
    val status: DownloadStatusUi = DownloadStatusUi.IDLE,
    val overallProgress: Float = 0f,
    val modelsTotal: Int = 0,
    val modelsComplete: Int = 0,
    val estimatedTimeRemaining: String? = null,
    val currentSpeedMBs: Double? = null,
    val errorMessage: String? = null,
    val waitingForUnmeteredNetwork: Boolean = false,
    val postProcessProgress: Float? = null,
    val files: List<DownloadViewModel.FileProgressUiModel> = emptyList(),
    val wifiOnly: Boolean = true,
)
