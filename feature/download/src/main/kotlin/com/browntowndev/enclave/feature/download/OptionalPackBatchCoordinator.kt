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

/**
 * Coordinates essentials vs opt-in optional pack download batches, sequential queuing,
 * skip confirmation sheets, and per-pack failure containment for [DownloadViewModel] (ENC-856).
 */
// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class OptionalPackBatchCoordinator(
    internal val screenPlan: DownloadScreenPlan,
    internal val modelsResult: DownloadModelsResult,
    private val initialErrorMessage: String?,
    initialOrchestratorState: DownloadState,
    observeOptionalPackDecisions: ObserveOptionalPackDecisionsUseCase,
    private val setOptionalPackDecision: SetOptionalPackDecisionUseCase,
    internal val scope: CoroutineScope,
    internal val onStartBatch: suspend (DownloadModelsResult) -> Boolean,
    private val onCancelActiveWork: suspend () -> Unit,
    internal val onObserveWorkProgress: () -> Unit,
) {
    internal data class OptionalPackRuntimeState(
        val status: OptionalPackDownloadStatus = OptionalPackDownloadStatus.IDLE,
        val bytesDownloaded: Long = 0L,
        val totalBytes: Long = 0L,
        val progress: Float = 0f,
        val speedMBs: Double? = null,
        val postProcessProgress: Float? = null,
        val errorMessage: String? = null,
    )

    internal val pendingOptionalQueue = ArrayDeque<String>()

    private val initialBatchTarget: DownloadBatchTarget? =
        if (screenPlan.hasMissingEssentials ||
            initialErrorMessage != null ||
            initialOrchestratorState.status in IN_FLIGHT_STATUSES
        ) {
            DownloadBatchTarget.Essential
        } else {
            null
        }

    internal val _activeBatch = MutableStateFlow(initialBatchTarget)
    val activeBatch: StateFlow<DownloadBatchTarget?> = _activeBatch.asStateFlow()

    private val _essentialsState = MutableStateFlow(initialOrchestratorState)
    val essentialsState: StateFlow<DownloadState> = _essentialsState.asStateFlow()

    internal val _optionalRuntimeStates =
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

    companion object {
        val IN_FLIGHT_STATUSES =
            setOf(DownloadStatus.DOWNLOADING, DownloadStatus.FINALIZING, DownloadStatus.PAUSED)
    }
}
