package com.browntowndev.enclave.feature.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.download.ObserveOptionalPackDecisionsUseCase
import com.browntowndev.enclave.application.usecase.download.ParseDownloadProgressUseCase
import com.browntowndev.enclave.application.usecase.download.SetOptionalPackDecisionUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.download.DownloadBatchTarget
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadScreenPlanner
import com.browntowndev.enclave.domain.model.download.DownloadState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.DownloadWorkLifecycle
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.OptionalDownloadPack
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.OptionalPackDownloadStatus
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel for the Model Download screen (ENC-856).
 *
 * Enforces mandatory auto-starting essential utilities separately from opt-in optional
 * capability packs, persists optional declines, and contains optional failures to their pack.
 */
@HiltViewModel(assistedFactory = DownloadViewModel.Factory::class)
@Suppress("TooManyFunctions", "LongParameterList")
class DownloadViewModel
    @AssistedInject
    constructor(
        private val modelDownloadOrchestrator: ModelDownloadOrchestratorPort,
        private val observeDownloadWork: ObserveDownloadWorkUseCase,
        private val parseDownloadProgress: ParseDownloadProgressUseCase,
        private val observeOptionalPackDecisions: ObserveOptionalPackDecisionsUseCase,
        private val setOptionalPackDecision: SetOptionalPackDecisionUseCase,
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
            private val IN_FLIGHT_STATUSES =
                setOf(DownloadStatus.DOWNLOADING, DownloadStatus.FINALIZING, DownloadStatus.PAUSED)
        }

        private data class OptionalPackRuntimeState(
            val status: OptionalPackDownloadStatus = OptionalPackDownloadStatus.IDLE,
            val bytesDownloaded: Long = 0L,
            val totalBytes: Long = 0L,
            val progress: Float = 0f,
            val speedMBs: Double? = null,
            val postProcessProgress: Float? = null,
            val errorMessage: String? = null,
        )

        private data class SheetSelection(
            val packId: String?,
            val rememberDecision: Boolean,
        )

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

        @Volatile
        private var downloadsStarted = false

        private val pendingOptionalQueue = ArrayDeque<String>()
        private val _activeBatch = MutableStateFlow(initialActiveBatchTarget())
        private val _essentialsState = MutableStateFlow(initialEssentialsState())
        private val _optionalRuntimeStates =
            MutableStateFlow(
                screenPlan.optionalPacks.associate { pack ->
                    pack.packId to OptionalPackRuntimeState(totalBytes = pack.totalBytes)
                },
            )
        private val _sessionSkippedPackIds = MutableStateFlow<Set<String>>(emptySet())
        private val _skipSheetPackId = MutableStateFlow<String?>(null)
        private val _rememberSkipDecision = MutableStateFlow(true)
        private val _wifiOnly = MutableStateFlow(true)

        private val sheetSelectionFlow =
            combine(_skipSheetPackId, _rememberSkipDecision) { packId, remember ->
                SheetSelection(packId = packId, rememberDecision = remember)
            }

        private val optionalPacksStateFlow =
            combine(
                _optionalRuntimeStates,
                observeOptionalPackDecisions(),
                _sessionSkippedPackIds,
            ) { runtimeStates, decisions, sessionSkipped ->
                buildOptionalPackUiModels(runtimeStates, decisions, sessionSkipped)
            }

        val uiState: StateFlow<DownloadUiState> =
            combine(
                _essentialsState,
                _wifiOnly,
                optionalPacksStateFlow,
                sheetSelectionFlow,
            ) { state, wifiOnly, optionalPacks, sheet ->
                val canContinue =
                    DownloadScreenPlanner.canLeaveDownloadScreen(
                        essentialsStatus = state.status,
                        hasMissingEssentials = screenPlan.hasMissingEssentials,
                        hasInitialError = initialErrorMessage != null,
                    )
                val activeSheet =
                    sheet.packId?.let { id ->
                        optionalPacks.firstOrNull { it.packId == id }?.let { pack ->
                            SkipOptionalPackSheetUi(
                                packId = pack.packId,
                                displayName = pack.displayName,
                                isDownloading =
                                    pack.status == OptionalPackStatusUi.DOWNLOADING ||
                                        pack.status == OptionalPackStatusUi.FINALIZING,
                                rememberDecision = sheet.rememberDecision,
                            )
                        }
                    }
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
                    optionalPacks = optionalPacks,
                    canContinue = canContinue,
                    autoNavigateOnReady =
                        DownloadScreenPlanner.shouldAutoNavigate(
                            hasOptionalPacks = screenPlan.optionalPacks.isNotEmpty(),
                            canLeave = canContinue,
                        ),
                    skipSheet = activeSheet,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = DownloadUiState(wifiOnly = true),
            )

        init {
            viewModelScope.launch {
                modelDownloadOrchestrator.downloadState.collect { state ->
                    handleOrchestratorState(state)
                }
            }

            if (initialErrorMessage != null) {
                val currentStatus = modelDownloadOrchestrator.downloadState.value.status
                val downloadsInProgress = currentStatus in IN_FLIGHT_STATUSES
                if (!downloadsInProgress) {
                    modelDownloadOrchestrator.initializeWithStartupResult(modelsResult)
                }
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
                    observeWorkProgress()
                    if (autoStartDownloads && screenPlan.hasMissingEssentials) {
                        loggingPort.debug(
                            TAG,
                            "[TRACE] init: ${screenPlan.essentialModelsResult.modelsToDownload.size} essential models to download",
                        )
                        startDownloads()
                    } else if (!screenPlan.hasMissingEssentials) {
                        loggingPort.debug(TAG, "[TRACE] init: No essential models missing")
                    } else {
                        loggingPort.debug(
                            TAG,
                            "[TRACE] init: Essential models missing (auto-start disabled, waiting for UI trigger)",
                        )
                    }
                }
            }
        }

        private fun initialActiveBatchTarget(): DownloadBatchTarget? {
            val currentStatus = modelDownloadOrchestrator.downloadState.value.status
            return if (screenPlan.hasMissingEssentials ||
                initialErrorMessage != null ||
                currentStatus in IN_FLIGHT_STATUSES
            ) {
                DownloadBatchTarget.Essential
            } else {
                null
            }
        }

        private fun initialEssentialsState(): DownloadState =
            if (!screenPlan.hasMissingEssentials && initialActiveBatchTarget() == null) {
                DownloadState(status = DownloadStatus.READY, overallProgress = 1f)
            } else {
                modelDownloadOrchestrator.downloadState.value
            }

        private fun buildOptionalPackUiModels(
            runtimeStates: Map<String, OptionalPackRuntimeState>,
            decisions: Map<String, OptionalPackDecision>,
            sessionSkipped: Set<String>,
        ): List<OptionalPackUiModel> =
            screenPlan.optionalPacks.mapNotNull { pack ->
                val runtime = runtimeStates[pack.packId] ?: OptionalPackRuntimeState(totalBytes = pack.totalBytes)
                val persistedDeclined = decisions[pack.packId] == OptionalPackDecision.DECLINED
                if (persistedDeclined || pack.packId in sessionSkipped) {
                    return@mapNotNull null
                }
                val uiStatus = runtime.status.toUi() ?: return@mapNotNull null
                OptionalPackUiModel(
                    packId = pack.packId,
                    displayName = pack.displayName,
                    totalBytes = runtime.totalBytes.takeIf { it > 0L } ?: pack.totalBytes,
                    bytesDownloaded = runtime.bytesDownloaded,
                    progress = runtime.progress,
                    speedMBs = runtime.speedMBs,
                    postProcessProgress = runtime.postProcessProgress,
                    status = uiStatus,
                    errorMessage = runtime.errorMessage,
                )
            }

        private fun handleOrchestratorState(state: DownloadState) {
            when (val target = _activeBatch.value) {
                DownloadBatchTarget.Essential -> {
                    _essentialsState.value = state
                    if (state.status == DownloadStatus.READY && initialErrorMessage == null) {
                        _activeBatch.value = null
                        startNextQueuedOptionalPack()
                    }
                }
                is DownloadBatchTarget.Optional -> {
                    val pack = screenPlan.optionalPacks.firstOrNull { it.packId == target.packId } ?: return
                    applyOptionalBatchState(pack, state)
                }
                null -> Unit
            }
        }

        private fun applyOptionalBatchState(
            pack: OptionalDownloadPack,
            state: DownloadState,
        ) {
            val packFiles =
                state.currentDownloads
                    .filter { it.sha256.lowercase() in pack.fileShas }
                    .ifEmpty { state.currentDownloads }
            val hasFailedFile =
                state.status == DownloadStatus.ERROR || packFiles.any { it.status == FileStatus.FAILED }
            if (hasFailedFile) {
                val failureMessage = state.errorMessage ?: "Download failed"
                updateOptionalRuntime(pack.packId) {
                    copy(
                        status = OptionalPackDownloadStatus.FAILED,
                        speedMBs = null,
                        errorMessage = failureMessage,
                    )
                }
                _activeBatch.value = null
                startNextQueuedOptionalPack()
                return
            }
            when (state.status) {
                DownloadStatus.READY -> {
                    updateOptionalRuntime(pack.packId) {
                        copy(
                            status = OptionalPackDownloadStatus.COMPLETE,
                            bytesDownloaded = pack.totalBytes,
                            totalBytes = pack.totalBytes,
                            progress = 1f,
                            speedMBs = null,
                            postProcessProgress = null,
                            errorMessage = null,
                        )
                    }
                    _activeBatch.value = null
                    startNextQueuedOptionalPack()
                }
                DownloadStatus.FINALIZING -> {
                    val extractProgress = state.postProcessProgress ?: state.overallProgress
                    updateOptionalRuntime(pack.packId) {
                        copy(
                            status = OptionalPackDownloadStatus.FINALIZING,
                            bytesDownloaded = pack.totalBytes,
                            totalBytes = pack.totalBytes,
                            progress = extractProgress.coerceIn(0f, 1f),
                            speedMBs = null,
                            postProcessProgress = state.postProcessProgress,
                            errorMessage = null,
                        )
                    }
                }
                DownloadStatus.DOWNLOADING,
                DownloadStatus.WIFI_BLOCKED,
                -> {
                    val downloaded = packFiles.sumOf { it.bytesDownloaded }
                    val total = packFiles.sumOf { it.totalBytes }.takeIf { it > 0L } ?: pack.totalBytes
                    val computedProgress =
                        if (total > 0L && packFiles.isNotEmpty()) {
                            (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        } else {
                            state.overallProgress.coerceIn(0f, 1f)
                        }
                    updateOptionalRuntime(pack.packId) {
                        copy(
                            status = OptionalPackDownloadStatus.DOWNLOADING,
                            bytesDownloaded = downloaded,
                            totalBytes = total,
                            progress = computedProgress,
                            speedMBs = state.currentSpeedMBs,
                            errorMessage = null,
                        )
                    }
                }
                else -> Unit
            }
        }

        private fun updateOptionalRuntime(
            packId: String,
            transform: OptionalPackRuntimeState.() -> OptionalPackRuntimeState,
        ) {
            _optionalRuntimeStates.update { states ->
                val current = states[packId] ?: OptionalPackRuntimeState()
                states + (packId to current.transform())
            }
        }

        fun checkModels() {
            loggingPort.debug(TAG, "Checking models...")
            viewModelScope.launch {
                val essentialMissing = screenPlan.essentialModelsResult.modelsToDownload
                if (essentialMissing.isNotEmpty()) {
                    val currentStatus = _essentialsState.value.status
                    val isStalledStatus =
                        currentStatus != DownloadStatus.DOWNLOADING &&
                            currentStatus != DownloadStatus.PAUSED &&
                            currentStatus != DownloadStatus.WIFI_BLOCKED &&
                            currentStatus != DownloadStatus.ERROR
                    if (downloadsStarted && isStalledStatus) {
                        loggingPort.debug(TAG, "checkModels: downloadsStarted=true but status=$currentStatus, resetting guard")
                        downloadsStarted = false
                    }
                    startDownloads()
                } else {
                    loggingPort.debug(TAG, "All essential models are ready")
                }
            }
        }

        fun schedulePendingDownloadCheck() {
            loggingPort.debug(TAG, "Scheduling pending download check for when app is foregrounded")
            hasPendingDownloadCheck = true
            if (isInForeground) {
                onAppForegrounded()
            }
        }

        fun startDownloads() {
            if (!screenPlan.hasMissingEssentials || downloadsStarted) {
                loggingPort.debug(TAG, "startDownloads: skipping (hasMissingEssentials=${screenPlan.hasMissingEssentials})")
                return
            }
            downloadsStarted = true
            _activeBatch.value = DownloadBatchTarget.Essential
            loggingPort.debug(TAG, "startDownloads called for essentials (wifiOnly=${_wifiOnly.value})")

            viewModelScope.launch {
                modelDownloadOrchestrator.startDownloads(
                    modelsResult = screenPlan.essentialModelsResult,
                    wifiOnly = _wifiOnly.value,
                )
                observeWorkProgress()
            }
        }

        fun downloadOptionalPack(packId: String) {
            val pack = screenPlan.optionalPacks.firstOrNull { it.packId == packId } ?: return
            _sessionSkippedPackIds.update { it - packId }
            viewModelScope.launch {
                setOptionalPackDecision(packId, OptionalPackDecision.CHOSEN)
                val essentialsReady =
                    DownloadScreenPlanner.canLeaveDownloadScreen(
                        essentialsStatus = _essentialsState.value.status,
                        hasMissingEssentials = screenPlan.hasMissingEssentials,
                        hasInitialError = initialErrorMessage != null,
                    )
                if (essentialsReady && _activeBatch.value == null) {
                    startOptionalPackBatch(pack)
                } else {
                    enqueueOptionalPack(pack.packId)
                }
            }
        }

        fun retryOptionalPack(packId: String) {
            downloadOptionalPack(packId)
        }

        fun requestSkipOptionalPack(packId: String) {
            if (screenPlan.optionalPacks.none { it.packId == packId }) return
            _rememberSkipDecision.value = true
            _skipSheetPackId.value = packId
        }

        fun setRememberSkipDecision(remember: Boolean) {
            _rememberSkipDecision.value = remember
        }

        fun dismissSkipOptionalPackSheet() {
            _skipSheetPackId.value = null
        }

        fun confirmSkipOptionalPack() {
            val packId = _skipSheetPackId.value ?: return
            val remember = _rememberSkipDecision.value
            _skipSheetPackId.value = null
            pendingOptionalQueue.removeAll { it == packId }
            _sessionSkippedPackIds.update { it + packId }
            updateOptionalRuntime(packId) {
                copy(
                    status = OptionalPackDownloadStatus.SKIPPED,
                    speedMBs = null,
                    errorMessage = null,
                )
            }
            val wasDownloadingThisPack = _activeBatch.value == DownloadBatchTarget.Optional(packId)
            if (wasDownloadingThisPack) {
                _activeBatch.value = null
            }
            viewModelScope.launch {
                if (remember) {
                    setOptionalPackDecision(packId, OptionalPackDecision.DECLINED)
                }
                if (wasDownloadingThisPack) {
                    modelDownloadOrchestrator.cancelDownloads()
                    startNextQueuedOptionalPack()
                }
            }
        }

        private fun enqueueOptionalPack(packId: String) {
            if (_activeBatch.value == DownloadBatchTarget.Optional(packId)) {
                return
            }
            if (packId !in pendingOptionalQueue) {
                pendingOptionalQueue.addLast(packId)
            }
            updateOptionalRuntime(packId) {
                copy(
                    status = OptionalPackDownloadStatus.QUEUED,
                    speedMBs = null,
                    errorMessage = null,
                )
            }
        }

        private fun startNextQueuedOptionalPack() {
            val nextId = pendingOptionalQueue.removeFirstOrNull() ?: return
            val pack = screenPlan.optionalPacks.firstOrNull { it.packId == nextId } ?: return
            viewModelScope.launch {
                startOptionalPackBatch(pack)
            }
        }

        private suspend fun startOptionalPackBatch(pack: OptionalDownloadPack) {
            updateOptionalRuntime(pack.packId) {
                copy(
                    status = OptionalPackDownloadStatus.DOWNLOADING,
                    bytesDownloaded = 0L,
                    totalBytes = pack.totalBytes,
                    progress = 0f,
                    speedMBs = null,
                    postProcessProgress = null,
                    errorMessage = null,
                )
            }
            val packSlice = DownloadScreenPlanner.sliceForAssets(modelsResult, pack.assets)
            val started = modelDownloadOrchestrator.startDownloads(modelsResult = packSlice, wifiOnly = _wifiOnly.value)
            _activeBatch.value = DownloadBatchTarget.Optional(pack.packId)
            val currentState = modelDownloadOrchestrator.downloadState.value
            if (!started || currentState.status != DownloadStatus.IDLE) {
                handleOrchestratorState(currentState)
            }
            observeWorkProgress()
        }

        fun onAppForegrounded() {
            loggingPort.debug(TAG, "App foregrounded")
            isInForeground = true
            if (hasPendingDownloadCheck) {
                hasPendingDownloadCheck = false
                viewModelScope.launch { startDownloads() }
            }
        }

        fun onAppBackgrounded() {
            loggingPort.debug(TAG, "App backgrounded")
            isInForeground = false
        }

        fun pauseDownloads() {
            loggingPort.info(TAG, "User action: pause downloads")
            downloadsStarted = false
            modelDownloadOrchestrator.pauseDownloads()
        }

        fun resumeDownloads() {
            loggingPort.info(TAG, "User action: resume downloads")
            viewModelScope.launch { modelDownloadOrchestrator.resumeDownloads() }
        }

        fun cancelDownloads() {
            loggingPort.info(TAG, "User action: cancel downloads")
            viewModelScope.launch { modelDownloadOrchestrator.cancelDownloads() }
        }

        fun retryFailed() {
            loggingPort.info(TAG, "User action: retry failed downloads")
            downloadsStarted = false
            _activeBatch.value = DownloadBatchTarget.Essential
            viewModelScope.launch {
                modelDownloadOrchestrator.pauseDownloads()
                refreshDownloadPlan?.refresh()
                modelDownloadOrchestrator.retryFailed()
                observeWorkProgress()
            }
        }

        fun downloadOnMobileData() {
            loggingPort.info(TAG, "User action: download on mobile data (override WiFi-only)")
            _wifiOnly.value = false
            downloadsStarted = false
            viewModelScope.launch {
                modelDownloadOrchestrator.downloadOnMobileData()
                observeWorkProgress()
            }
        }

        fun setWifiOnly(enabled: Boolean) {
            loggingPort.debug(TAG, "User action: set WiFi-only to $enabled")
            _wifiOnly.value = enabled
        }

        private fun observeWorkProgress() {
            workObservationJob?.cancel()
            workObservationJob =
                viewModelScope.launch {
                    var previousState: DownloadWorkLifecycle? = null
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
                                loggingPort.debug(
                                    TAG,
                                    "[TRACE] observeWorkProgress: state=${workInfo.lifecycle}, progress=${workInfo.progressPercent}",
                                )
                            }
                            val currentDownloads = modelDownloadOrchestrator.downloadState.value.currentDownloads
                            val progressUpdate = parseDownloadProgress(currentDownloads)
                            if (progressUpdate != null) {
                                modelDownloadOrchestrator.updateFromProgressUpdate(progressUpdate)
                            }
                        }
                }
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
