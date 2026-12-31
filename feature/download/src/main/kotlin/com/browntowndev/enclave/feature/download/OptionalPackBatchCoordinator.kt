package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.application.usecase.download.ObserveOptionalPackDecisionsUseCase
import com.browntowndev.enclave.application.usecase.download.SetOptionalPackDecisionUseCase
import com.browntowndev.enclave.domain.model.download.DownloadBatchTarget
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadScreenPlan
import com.browntowndev.enclave.domain.model.download.DownloadScreenPlanner
import com.browntowndev.enclave.domain.model.download.DownloadState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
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

/** Batch use cases and callbacks for [OptionalPackBatchCoordinator], grouped like the ViewModel deps (ENC-943). */
internal class OptionalPackBatchDeps(
    val observeOptionalPackDecisions: ObserveOptionalPackDecisionsUseCase,
    val setOptionalPackDecision: SetOptionalPackDecisionUseCase,
    val onStartBatch: suspend (DownloadModelsResult) -> Boolean,
    val onCancelActiveWork: suspend () -> Unit,
    val onObserveWorkProgress: () -> Unit,
)

/**
 * Coordinates essentials vs opt-in optional pack download batches, sequential queuing,
 * skip confirmation sheets, and per-pack failure containment for [DownloadViewModel] (ENC-856).
 * Batch queuing and runtime state live in [OptionalPackBatchQueue]; orchestrator-state
 * projection lives in [OptionalPackStateProjector] (ENC-1412).
 */
internal class OptionalPackBatchCoordinator(
    internal val screenPlan: DownloadScreenPlan,
    internal val modelsResult: DownloadModelsResult,
    private val initialErrorMessage: String?,
    initialOrchestratorState: DownloadState,
    private val deps: OptionalPackBatchDeps,
    internal val scope: CoroutineScope,
) {
    private val initialBatchTarget: DownloadBatchTarget? =
        if (screenPlan.hasMissingEssentials ||
            initialErrorMessage != null ||
            initialOrchestratorState.status in IN_FLIGHT_STATUSES
        ) {
            DownloadBatchTarget.Essential
        } else {
            null
        }

    internal val batchQueue =
        OptionalPackBatchQueue(
            screenPlan = screenPlan,
            modelsResult = modelsResult,
            initialBatchTarget = initialBatchTarget,
            scope = scope,
            onStartBatch = deps.onStartBatch,
            onObserveWorkProgress = deps.onObserveWorkProgress,
        )
    internal val stateProjector = OptionalPackStateProjector(screenPlan, batchQueue)

    val activeBatch: StateFlow<DownloadBatchTarget?>
        get() = batchQueue.activeBatch

    private val _essentialsState = MutableStateFlow(initialOrchestratorState)
    val essentialsState: StateFlow<DownloadState> = _essentialsState.asStateFlow()

    private val _sessionSkippedPackIds = MutableStateFlow<Set<String>>(emptySet())
    private val _skipSheetPackId = MutableStateFlow<String?>(null)
    private val _rememberSkipDecision = MutableStateFlow(true)

    val optionalPacks: StateFlow<List<OptionalPackUiModel>> =
        combine(
            batchQueue.runtimeStates,
            deps.observeOptionalPackDecisions(),
            _sessionSkippedPackIds,
        ) { runtimeStates, decisions, sessionSkipped ->
            stateProjector.buildOptionalPackUiModels(runtimeStates, decisions, sessionSkipped)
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
        batchQueue.activeBatchFlow.value = DownloadBatchTarget.Essential
    }

    fun onOrchestratorState(state: DownloadState) {
        when (val target = batchQueue.activeBatchFlow.value) {
            DownloadBatchTarget.Essential -> {
                _essentialsState.value = state
                if (state.status == DownloadStatus.READY && initialErrorMessage == null) {
                    batchQueue.activeBatchFlow.value = null
                    batchQueue.launchNextQueuedOptionalPack()
                }
            }
            is DownloadBatchTarget.Optional -> {
                val pack = screenPlan.optionalPacks.firstOrNull { it.packId == target.packId } ?: return
                stateProjector.applyOptionalBatchState(pack, state)
            }
            null -> Unit
        }
    }

    fun downloadPack(packId: String) {
        val pack = screenPlan.optionalPacks.firstOrNull { it.packId == packId } ?: return
        _sessionSkippedPackIds.update { it - packId }
        scope.launch {
            deps.setOptionalPackDecision(packId, OptionalPackDecision.CHOSEN)
            val essentialsReady =
                DownloadScreenPlanner.canLeaveDownloadScreen(
                    essentialsStatus = _essentialsState.value.status,
                    hasMissingEssentials = screenPlan.hasMissingEssentials,
                    hasInitialError = initialErrorMessage != null,
                )
            if (essentialsReady && batchQueue.activeBatchFlow.value == null) {
                batchQueue.startOptionalPackBatchLoop(pack)
            } else {
                batchQueue.enqueueOptionalPack(pack.packId)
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
        batchQueue.removeFromQueue(packId)
        _sessionSkippedPackIds.update { it + packId }
        batchQueue.updateOptionalRuntime(packId) {
            copy(
                status = OptionalPackDownloadStatus.SKIPPED,
                speedMBs = null,
                errorMessage = null,
            )
        }
        val wasDownloadingThisPack = batchQueue.activeBatchFlow.value == DownloadBatchTarget.Optional(packId)
        if (wasDownloadingThisPack) {
            batchQueue.activeBatchFlow.value = null
        }
        scope.launch {
            if (remember) {
                deps.setOptionalPackDecision(packId, OptionalPackDecision.DECLINED)
            }
            if (wasDownloadingThisPack) {
                deps.onCancelActiveWork()
                batchQueue.startNextQueuedLoop()
            }
        }
    }

    companion object {
        val IN_FLIGHT_STATUSES =
            setOf(DownloadStatus.DOWNLOADING, DownloadStatus.FINALIZING, DownloadStatus.PAUSED)
    }
}
