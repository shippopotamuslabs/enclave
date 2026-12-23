package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.application.usecase.download.ObserveOptionalPackDecisionsUseCase
import com.browntowndev.enclave.application.usecase.download.SetOptionalPackDecisionUseCase
import com.browntowndev.enclave.domain.model.download.DownloadBatchTarget
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadScreenPlan
import com.browntowndev.enclave.domain.model.download.DownloadScreenPlanner
import com.browntowndev.enclave.domain.model.download.DownloadState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.OptionalDownloadPack
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.OptionalPackDownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates essentials vs opt-in optional pack download batches, sequential queuing,
 * skip confirmation sheets, and per-pack failure containment for [DownloadViewModel] (ENC-856).
 */
internal class OptionalPackBatchCoordinator(
    private val screenPlan: DownloadScreenPlan,
    private val modelsResult: DownloadModelsResult,
    private val initialErrorMessage: String?,
    initialOrchestratorState: DownloadState,
    observeOptionalPackDecisions: ObserveOptionalPackDecisionsUseCase,
    private val setOptionalPackDecision: SetOptionalPackDecisionUseCase,
    private val scope: CoroutineScope,
    private val onStartBatch: suspend (DownloadModelsResult) -> Boolean,
    private val onCancelActiveWork: suspend () -> Unit,
    private val onObserveWorkProgress: () -> Unit,
) {
    private data class OptionalPackRuntimeState(
        val status: OptionalPackDownloadStatus = OptionalPackDownloadStatus.IDLE,
        val bytesDownloaded: Long = 0L,
        val totalBytes: Long = 0L,
        val progress: Float = 0f,
        val speedMBs: Double? = null,
        val postProcessProgress: Float? = null,
        val errorMessage: String? = null,
    )

    private val pendingOptionalQueue = ArrayDeque<String>()

    private val initialBatchTarget: DownloadBatchTarget? =
        if (screenPlan.hasMissingEssentials ||
            initialErrorMessage != null ||
            initialOrchestratorState.status in IN_FLIGHT_STATUSES
        ) {
            DownloadBatchTarget.Essential
        } else {
            null
        }

    private val _activeBatch = MutableStateFlow(initialBatchTarget)
    val activeBatch: StateFlow<DownloadBatchTarget?> = _activeBatch.asStateFlow()

    private val _essentialsState = MutableStateFlow(initialOrchestratorState)
    val essentialsState: StateFlow<DownloadState> = _essentialsState.asStateFlow()

    private val _optionalRuntimeStates =
        MutableStateFlow(
            screenPlan.optionalPacks.associate { pack ->
                pack.packId to OptionalPackRuntimeState(totalBytes = pack.totalBytes)
            },
        )
    private val _sessionSkippedPackIds = MutableStateFlow<Set<String>>(emptySet())
    private val _skipSheetPackId = MutableStateFlow<String?>(null)
    private val _rememberSkipDecision = MutableStateFlow(true)

    val optionalPacks: StateFlow<List<OptionalPackUiModel>> =
        combine(
            _optionalRuntimeStates,
            observeOptionalPackDecisions(),
            _sessionSkippedPackIds,
        ) { runtimeStates, decisions, sessionSkipped ->
            buildOptionalPackUiModels(runtimeStates, decisions, sessionSkipped)
        }.stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList(),
        )

    val skipSheet: StateFlow<SkipOptionalPackSheetUi?> =
        combine(_skipSheetPackId, _rememberSkipDecision, optionalPacks) { packId, remember, packs ->
            packId?.let { id ->
                packs.firstOrNull { it.packId == id }?.let { pack ->
                    SkipOptionalPackSheetUi(
                        packId = pack.packId,
                        displayName = pack.displayName,
                        isDownloading =
                            pack.status == OptionalPackStatusUi.DOWNLOADING ||
                                pack.status == OptionalPackStatusUi.FINALIZING,
                        rememberDecision = remember,
                    )
                }
            }
        }.stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    fun markEssentialsActive() {
        _activeBatch.value = DownloadBatchTarget.Essential
    }

    fun onOrchestratorState(state: DownloadState) {
        when (val target = _activeBatch.value) {
            DownloadBatchTarget.Essential -> {
                _essentialsState.value = state
                if (state.status == DownloadStatus.READY && initialErrorMessage == null) {
                    _activeBatch.value = null
                    launchNextQueuedOptionalPack()
                }
            }
            is DownloadBatchTarget.Optional -> {
                val pack = screenPlan.optionalPacks.firstOrNull { it.packId == target.packId } ?: return
                applyOptionalBatchState(pack, state)
            }
            null -> Unit
        }
    }

    fun downloadPack(packId: String) {
        val pack = screenPlan.optionalPacks.firstOrNull { it.packId == packId } ?: return
        _sessionSkippedPackIds.update { it - packId }
        scope.launch {
            setOptionalPackDecision(packId, OptionalPackDecision.CHOSEN)
            val essentialsReady =
                DownloadScreenPlanner.canLeaveDownloadScreen(
                    essentialsStatus = _essentialsState.value.status,
                    hasMissingEssentials = screenPlan.hasMissingEssentials,
                    hasInitialError = initialErrorMessage != null,
                )
            if (essentialsReady && _activeBatch.value == null) {
                startOptionalPackBatchLoop(pack)
            } else {
                enqueueOptionalPack(pack.packId)
            }
        }
    }

    fun requestSkip(packId: String) {
        if (screenPlan.optionalPacks.none { it.packId == packId }) return
        _rememberSkipDecision.value = true
        _skipSheetPackId.value = packId
    }

    fun setRememberSkipDecision(remember: Boolean) {
        _rememberSkipDecision.value = remember
    }

    fun dismissSkipSheet() {
        _skipSheetPackId.value = null
    }

    fun confirmSkip() {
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
        scope.launch {
            if (remember) {
                setOptionalPackDecision(packId, OptionalPackDecision.DECLINED)
            }
            if (wasDownloadingThisPack) {
                onCancelActiveWork()
                startNextQueuedLoop()
            }
        }
    }

    private fun buildOptionalPackUiModels(
        runtimeStates: Map<String, OptionalPackRuntimeState>,
        decisions: Map<String, OptionalPackDecision>,
        sessionSkipped: Set<String>,
    ): List<OptionalPackUiModel> =
        screenPlan.optionalPacks.mapNotNull { pack ->
            val persistedDeclined = decisions[pack.packId] == OptionalPackDecision.DECLINED
            if (persistedDeclined || pack.packId in sessionSkipped) {
                return@mapNotNull null
            }
            val runtime = runtimeStates[pack.packId] ?: OptionalPackRuntimeState(totalBytes = pack.totalBytes)
            OptionalPackUiModel(
                packId = pack.packId,
                displayName = pack.displayName,
                totalBytes = runtime.totalBytes.takeIf { it > 0L } ?: pack.totalBytes,
                bytesDownloaded = runtime.bytesDownloaded,
                progress = runtime.progress,
                speedMBs = runtime.speedMBs,
                postProcessProgress = runtime.postProcessProgress,
                status = runtime.status.toUi(),
                errorMessage = runtime.errorMessage,
            )
        }

    private fun applyOptionalBatchState(
        pack: OptionalDownloadPack,
        state: DownloadState,
    ) {
        val packFiles = state.currentDownloads.filter { it.sha256.lowercase() in pack.fileShas }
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
            launchNextQueuedOptionalPack()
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
                launchNextQueuedOptionalPack()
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
                applyDownloadingOptionalBatchState(pack = pack, state = state, packFiles = packFiles)
            }
            else -> Unit
        }
    }

    private fun applyDownloadingOptionalBatchState(
        pack: OptionalDownloadPack,
        state: DownloadState,
        packFiles: List<FileProgress>,
    ) {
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

    private fun launchNextQueuedOptionalPack() {
        scope.launch {
            startNextQueuedLoop()
        }
    }

    private suspend fun startNextQueuedLoop() {
        if (_activeBatch.value != null) return
        val nextId = pendingOptionalQueue.removeFirstOrNull() ?: return
        val pack = screenPlan.optionalPacks.firstOrNull { it.packId == nextId } ?: return
        startOptionalPackBatchLoop(pack)
    }

    private suspend fun startOptionalPackBatchLoop(initialPack: OptionalDownloadPack) {
        var currentPack: OptionalDownloadPack? = initialPack
        while (currentPack != null) {
            val pack = currentPack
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
            // Set active target before starting orchestrator work so all emissions attribute to this pack.
            _activeBatch.value = DownloadBatchTarget.Optional(pack.packId)
            val packSlice = DownloadScreenPlanner.sliceForAssets(modelsResult, pack.assets)
            val started = onStartBatch(packSlice)
            if (started) {
                onObserveWorkProgress()
                return
            }
            updateOptionalRuntime(pack.packId) {
                copy(
                    status = OptionalPackDownloadStatus.FAILED,
                    speedMBs = null,
                    errorMessage = "Download failed",
                )
            }
            if (_activeBatch.value == DownloadBatchTarget.Optional(pack.packId)) {
                _activeBatch.value = null
            }
            val nextId = pendingOptionalQueue.removeFirstOrNull()
            currentPack = nextId?.let { id -> screenPlan.optionalPacks.firstOrNull { it.packId == id } }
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

    companion object {
        val IN_FLIGHT_STATUSES =
            setOf(DownloadStatus.DOWNLOADING, DownloadStatus.FINALIZING, DownloadStatus.PAUSED)
    }
}
