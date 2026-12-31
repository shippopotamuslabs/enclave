package com.browntowndev.enclave.feature.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.download.ObserveOptionalPackDecisionsUseCase
import com.browntowndev.enclave.application.usecase.download.ParseDownloadProgressUseCase
import com.browntowndev.enclave.application.usecase.download.SetOptionalPackDecisionUseCase
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.download.DownloadBatchTarget
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadScreenPlanner
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.DownloadWorkLifecycle
import com.browntowndev.enclave.domain.model.download.FileProgress
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel for the Model Download screen (ENC-856).
 *
 * Enforces mandatory auto-starting essential utilities separately from opt-in optional
 * capability packs, persists optional declines, and contains optional failures to their pack.
 */
@HiltViewModel(assistedFactory = DownloadViewModel.Factory::class)
class DownloadViewModel
    @AssistedInject
    constructor(
        private val orchestratorDeps: DownloadOrchestratorDeps,
        private val optionalPackDeps: DownloadOptionalPackDeps,
        @Assisted private val modelsResult: DownloadModelsResult,
        @Assisted private val initialErrorMessage: String?,
        @Assisted private val autoStartDownloads: Boolean = true,
        @Assisted private val refreshDownloadPlan: DownloadPlanRefresher? = null,
    ) : ViewModel() {
        internal val modelDownloadOrchestrator: ModelDownloadOrchestratorPort
            get() = orchestratorDeps.modelDownloadOrchestrator
        private val observeDownloadWork: ObserveDownloadWorkUseCase
            get() = orchestratorDeps.observeDownloadWork
        private val parseDownloadProgress: ParseDownloadProgressUseCase
            get() = orchestratorDeps.parseDownloadProgress
        private val observeOptionalPackDecisions: ObserveOptionalPackDecisionsUseCase
            get() = optionalPackDeps.observeOptionalPackDecisions
        private val setOptionalPackDecision: SetOptionalPackDecisionUseCase
            get() = optionalPackDeps.setOptionalPackDecision
        private val errorHandler: ViewModelErrorHandler
            get() = optionalPackDeps.errorHandler
        internal val vmScope: CoroutineScope
            get() = viewModelScope
        companion object {
            internal const val TAG = "DownloadViewModel"
            private const val THROTTLE_MS = 5000L
        }

        private val screenPlan = DownloadScreenPlanner.buildPlan(modelsResult)

        private val utilityDisplayNameBySha256: Map<String, String> =
            modelsResult.utilityAssets
                .mapNotNull { asset ->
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

        internal fun FileProgress.toUiModel(): FileProgressUiModel {
            val displayName =
                if (modelTypes.isNotEmpty()) {
                    val names = modelTypes.map { it.displayName() }.distinct()
                    if (names.size == 1) names.first() else names.joinToString(" + ")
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

        private var lastTraceLogTime = 0L

        @Volatile
        private var isInForeground = false

        private var hasPendingDownloadCheck = false
        private var workObservationJob: Job? = null


        private val _wifiOnly = MutableStateFlow(true)
        internal val coordinator =
            OptionalPackBatchCoordinator(
                screenPlan = screenPlan,
                modelsResult = modelsResult,
                initialErrorMessage = initialErrorMessage,
                initialOrchestratorState = modelDownloadOrchestrator.downloadState.value,
                deps =
                    OptionalPackBatchDeps(
                        observeOptionalPackDecisions = observeOptionalPackDecisions,
                        setOptionalPackDecision = setOptionalPackDecision,
                        onStartBatch = { slice ->
                            modelDownloadOrchestrator.startDownloads(modelsResult = slice, wifiOnly = _wifiOnly.value)
                        },
                        onCancelActiveWork = { modelDownloadOrchestrator.cancelDownloads() },
                        onObserveWorkProgress = ::observeWorkProgress,
                    ),
                scope = viewModelScope,
            )

        /** Optional-pack actions owned by this ViewModel (ENC-1412); see [DownloadOptionalPackActions]. */
        internal val optionalPackActions = DownloadOptionalPackActions(coordinator)

        /** Pause/resume/cancel transport owned by this ViewModel (ENC-1412); see [DownloadTransportActions]. */
        internal val transportActions = DownloadTransportActions(modelDownloadOrchestrator, vmScope)

        val uiState: StateFlow<DownloadUiState> =
            combine(
                coordinator.essentialsState,
                coordinator.activeBatch,
                _wifiOnly,
                coordinator.optionalPacks,
                coordinator.skipSheet,
            ) { state, activeBatch, wifiOnly, optionalPacks, skipSheet ->
                val essentialsAlreadySatisfied =
                    !screenPlan.hasMissingEssentials &&
                        initialErrorMessage == null &&
                        activeBatch != DownloadBatchTarget.Essential &&
                        state.status !in OptionalPackBatchCoordinator.IN_FLIGHT_STATUSES
                val effectiveStatus = if (essentialsAlreadySatisfied) DownloadStatus.READY else state.status
                val effectiveProgress = if (essentialsAlreadySatisfied) 1f else state.overallProgress
                val canContinue =
                    DownloadScreenPlanner.canLeaveDownloadScreen(
                        essentialsStatus = effectiveStatus,
                        hasMissingEssentials = screenPlan.hasMissingEssentials,
                        hasInitialError = initialErrorMessage != null,
                    )
                DownloadUiState(
                    status = effectiveStatus.toUi(),
                    overallProgress = effectiveProgress,
                    modelsTotal = state.modelsTotal,
                    modelsComplete = state.modelsComplete,
                    estimatedTimeRemaining = state.estimatedTimeRemaining,
                    currentSpeedMBs = state.currentSpeedMBs,
                    errorMessage = state.errorMessage,
                    waitingForUnmeteredNetwork = state.waitingForUnmeteredNetwork,
                    postProcessProgress = state.postProcessProgress,
                    files = state.currentDownloads.map { it.toUiModel() },
                    wifiOnly = wifiOnly,
                    optionalPacks = optionalPacks,
                    canContinue = canContinue,
                    autoNavigateOnReady =
                        DownloadScreenPlanner.shouldAutoNavigate(
                            hasOptionalPacks = screenPlan.optionalPacks.isNotEmpty(),
                            canLeave = canContinue,
                        ),
                    skipSheet = skipSheet,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = DownloadUiState(wifiOnly = true),
            )

        init {
            modelDownloadOrchestrator.downloadState
                .onEach { state -> coordinator.onOrchestratorState(state) }
                .launchIn(viewModelScope)

            if (initialErrorMessage != null) {
                val currentStatus = modelDownloadOrchestrator.downloadState.value.status
                val downloadsInProgress = currentStatus in OptionalPackBatchCoordinator.IN_FLIGHT_STATUSES
                if (!downloadsInProgress) {
                    modelDownloadOrchestrator.initializeWithStartupResult(modelsResult)
                }
                errorHandler.handleDownloadFailure(
                    operationName = "model.download.init",
                    userMessage = initialErrorMessage,
                    cause = Exception(initialErrorMessage),
                    devMessage = "App initialization failed",
                )
                modelDownloadOrchestrator.setError(initialErrorMessage)
            } else {
                viewModelScope.launch {
                    observeWorkProgress()
                    if (autoStartDownloads && screenPlan.hasMissingEssentials) {
                        DebugLog.d(
                            TAG,
                            "[TRACE] init: ${screenPlan.essentialModelsResult.modelsToDownload.size} essential models to download",
                        )
                        startDownloads()
                    } else if (!screenPlan.hasMissingEssentials) {
                        DebugLog.d(TAG, "[TRACE] init: No essential models missing")
                    } else {
                        DebugLog.d(
                            TAG,
                            "[TRACE] init: Essential models missing (auto-start disabled, waiting for UI trigger)",
                        )
                    }
                }
            }
        }

        fun checkModels() {
            DebugLog.d(TAG, "Checking models...")
            viewModelScope.launch {
                val essentialMissing = screenPlan.essentialModelsResult.modelsToDownload
                if (essentialMissing.isNotEmpty()) {
                    val currentStatus = coordinator.essentialsState.value.status
                    val isStalledStatus =
                        currentStatus != DownloadStatus.DOWNLOADING &&
                            currentStatus != DownloadStatus.PAUSED &&
                            currentStatus != DownloadStatus.WIFI_BLOCKED &&
                            currentStatus != DownloadStatus.ERROR
                    if (transportActions.downloadsStarted && isStalledStatus) {
                        DebugLog.d(TAG, "checkModels: downloadsStarted=true but status=$currentStatus, resetting guard")
                        transportActions.downloadsStarted = false
                    }
                    startDownloads()
                } else {
                    DebugLog.d(TAG, "All essential models are ready")
                }
            }
        }

        fun schedulePendingDownloadCheck() {
            DebugLog.d(TAG, "Scheduling pending download check for when app is foregrounded")
            hasPendingDownloadCheck = true
            if (isInForeground) {
                onAppForegrounded()
            }
        }

        fun startDownloads() {
            if (!screenPlan.hasMissingEssentials || transportActions.downloadsStarted) {
                DebugLog.d(TAG, "startDownloads: skipping (hasMissingEssentials=${screenPlan.hasMissingEssentials})")
                return
            }
            transportActions.downloadsStarted = true
            coordinator.markEssentialsActive()
            DebugLog.d(TAG, "startDownloads called for essentials (wifiOnly=${_wifiOnly.value})")

            viewModelScope.launch {
                modelDownloadOrchestrator.startDownloads(
                    modelsResult = screenPlan.essentialModelsResult,
                    wifiOnly = _wifiOnly.value,
                )
                observeWorkProgress()
            }
        }

        fun onAppForegrounded() {
            DebugLog.d(TAG, "App foregrounded")
            isInForeground = true
            if (hasPendingDownloadCheck) {
                hasPendingDownloadCheck = false
                viewModelScope.launch { startDownloads() }
            }
        }

        fun onAppBackgrounded() {
            DebugLog.d(TAG, "App backgrounded")
            isInForeground = false
        }

        fun retryFailed() {
            DebugLog.i(TAG, "User action: retry failed downloads")
            transportActions.downloadsStarted = false
            coordinator.markEssentialsActive()
            viewModelScope.launch {
                modelDownloadOrchestrator.pauseDownloads()
                refreshDownloadPlan?.refresh()
                modelDownloadOrchestrator.retryFailed()
                observeWorkProgress()
            }
        }

        fun downloadOnMobileData() {
            DebugLog.i(TAG, "User action: download on mobile data (override WiFi-only)")
            _wifiOnly.value = false
            transportActions.downloadsStarted = false
            viewModelScope.launch {
                modelDownloadOrchestrator.downloadOnMobileData()
                observeWorkProgress()
            }
        }

        fun setWifiOnly(enabled: Boolean) {
            DebugLog.d(TAG, "User action: set WiFi-only to $enabled")
            _wifiOnly.value = enabled
        }

        private fun observeWorkProgress() {
            workObservationJob?.cancel()
            var previousState: DownloadWorkLifecycle? = null
            workObservationJob =
                observeDownloadWork()
                    .filterNotNull()
                    .onEach { workInfo ->
                        val currentTime = System.currentTimeMillis()
                        val shouldLog = currentTime - lastTraceLogTime >= THROTTLE_MS
                        if (previousState != workInfo.lifecycle) {
                            DebugLog.d(
                                TAG,
                                "[TRACE] observeWorkProgress: State changed " +
                                    "${previousState?.name ?: "NULL"} -> ${workInfo.lifecycle.name}",
                            )
                            previousState = workInfo.lifecycle
                        }
                        if (shouldLog) {
                            lastTraceLogTime = currentTime
                            DebugLog.d(
                                TAG,
                                "[TRACE] observeWorkProgress: state=${workInfo.lifecycle}, progress=${workInfo.progressPercent}",
                            )
                        }
                        val currentDownloads = modelDownloadOrchestrator.downloadState.value.currentDownloads
                        val progressUpdate = parseDownloadProgress(currentDownloads)
                        if (progressUpdate != null) {
                            modelDownloadOrchestrator.updateFromProgressUpdate(progressUpdate)
                        }
                    }.launchIn(viewModelScope)
        }
    }

/** Single presentation state for the download screen (ENC-232, ENC-856). */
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
    val optionalPacks: List<OptionalPackUiModel> = emptyList(),
    val canContinue: Boolean = false,
    val autoNavigateOnReady: Boolean = false,
    val skipSheet: SkipOptionalPackSheetUi? = null,
)
