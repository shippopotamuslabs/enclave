package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentBranchesUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacSessionCheckpointsUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacSessionUseCase
import com.browntowndev.enclave.core.ui.cac.cacRemoteExceptionCopy
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacCreateSessionRequest
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.CacBranchesLoadStateUi
import com.browntowndev.enclave.feature.chat.CacCheckpointsLoadStateUi
import com.browntowndev.enclave.feature.chat.CacChooserModeUi
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacRestoreStateUi
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import com.browntowndev.enclave.feature.chat.ChatOperationNames
import com.browntowndev.enclave.feature.chat.handleChatExceptionalFailure
import com.browntowndev.enclave.feature.chat.handleChatFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Coordinator-owned callbacks the drill-down restore needs without holding the coordinator (ENC-1494). */
internal class CacSessionDrillDownRestoreHooks(
    val shared: CacSessionSharedState,
    val startCacSessionUseCase: StartCacSessionUseCase,
    val errorHandler: ViewModelErrorHandler,
    val chatIdProvider: suspend () -> String,
    val bindingProvider: suspend (String) -> CacChatBinding?,
)

/**
 * Owns Remote session environment drill-down state and parallel loading of
 * live branches + session checkpoints (ENC-1494). Never hard-codes branch
 * names and never falls back to Fresh on restore failure. Sole writer of
 * [CacChooserStepUi.EnvironmentDetail.restoreState] transitions.
 */
// ENC-1494 (LargeClass, TooManyFunctions, kept): drill-down state machine, parallel loaders, and restore execution in one owner; splitting restore writes out would scatter restoreState ownership.
@Suppress("LargeClass", "TooManyFunctions")
internal class CacSessionChooserDrillDownController(
    private val uiState: MutableStateFlow<CacSessionUiState>,
    private val jobs: CacSessionChooserJobs,
    private val listCacEnvironmentBranchesUseCase: ListCacEnvironmentBranchesUseCase,
    private val listCacSessionCheckpointsUseCase: ListCacSessionCheckpointsUseCase,
    private val restoreHooks: CacSessionDrillDownRestoreHooks,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
) {
    fun openEnvironmentDrillDown(
        scope: CoroutineScope,
        environmentName: String,
    ) {
        val chooser = uiState.value.chooser ?: return
        val row = chooser.environments.firstOrNull { it.name == environmentName } ?: return
        val hasRepo = row.repoSlug.isNotBlank()
        jobs.cancelDrillDownJobs()
        uiState.update { state ->
            val current = state.chooser ?: return@update state
            state.copy(
                chooser =
                    current.copy(
                        selectedEnvironment = environmentName,
                        project = row.repoSlug,
                        justAddedEnvironment = null,
                        step =
                            CacChooserStepUi.EnvironmentDetail(
                                environmentName = environmentName,
                                mode = CacChooserModeUi.FRESH,
                                branchesState = if (hasRepo) CacBranchesLoadStateUi.Loading else CacBranchesLoadStateUi.Idle,
                                checkpointsState = if (hasRepo) CacCheckpointsLoadStateUi.Loading else CacCheckpointsLoadStateUi.Idle,
                            ),
                    ),
            )
        }
        if (hasRepo) {
            loadBranches(scope, environmentName)
            loadCheckpoints(scope, environmentName)
        }
    }

    fun onDrillDownBack() {
        val detail = currentDetail() ?: return
        when (detail.restoreState) {
            is CacRestoreStateUi.Restoring -> return
            is CacRestoreStateUi.Failed -> updateDetail(detail.environmentName) { it.copy(restoreState = CacRestoreStateUi.Idle) }
            is CacRestoreStateUi.Idle -> {
                jobs.cancelDrillDownJobs()
                uiState.update { state ->
                    state.chooser?.let { state.copy(chooser = it.toBrowseStep()) } ?: state
                }
            }
        }
    }

    fun onModeSelected(mode: CacChooserModeUi) {
        val chooser = uiState.value.chooser ?: return
        val detail = chooser.step as? CacChooserStepUi.EnvironmentDetail ?: return
        if (detail.restoreState is CacRestoreStateUi.Restoring) return
        val hasRepo = chooser.selectedEnvironmentRow?.repoSlug?.isNotBlank() == true
        if (!hasRepo && mode != CacChooserModeUi.FRESH) return
        updateDetail(detail.environmentName) {
            it.copy(mode = mode, restoreState = CacRestoreStateUi.Idle)
        }
    }

    fun onBranchSelected(branch: String) {
        val detail = currentDetail() ?: return
        if (detail.restoreState is CacRestoreStateUi.Restoring) return
        updateDetail(detail.environmentName) { it.copy(selectedBranch = branch) }
    }

    fun onCheckpointSelected(checkpointId: String) {
        val detail = currentDetail() ?: return
        if (detail.restoreState is CacRestoreStateUi.Restoring) return
        val loaded = detail.checkpointsState as? CacCheckpointsLoadStateUi.Loaded ?: return
        if (!loaded.hasActiveCheckpoint(checkpointId)) return
        updateDetail(detail.environmentName) { it.copy(selectedCheckpointId = checkpointId) }
    }

    fun retryBranchesLoad(scope: CoroutineScope) {
        val detail = currentDetail() ?: return
        loadBranches(scope, detail.environmentName)
    }

    fun retryCheckpointsLoad(scope: CoroutineScope) {
        val detail = currentDetail() ?: return
        loadCheckpoints(scope, detail.environmentName)
    }

    fun onRetryRestore(scope: CoroutineScope) {
        val chooser = uiState.value.chooser ?: return
        val detail = chooser.step as? CacChooserStepUi.EnvironmentDetail ?: return
        val failed = detail.restoreState as? CacRestoreStateUi.Failed ?: return
        if (uiState.value.access != CacAccessUi.Live || uiState.value.isStarting) return
        startCheckpointRestore(
            scope = scope,
            environment = detail.environmentName,
            project = chooser.project.trim().takeIf { it.isNotBlank() },
            checkpointId = failed.checkpointId,
        )
    }

    fun startCheckpointRestore(
        scope: CoroutineScope,
        environment: String,
        project: String?,
        checkpointId: String,
    ) {
        updateDetail(environment) { it.copy(restoreState = CacRestoreStateUi.Restoring(checkpointId)) }
        uiState.update { it.copy(isStarting = true) }
        restoreHooks.shared.startJob =
            scope.launch {
                var chatId: String? = null
                var sessionIdBefore: String? = null
                try {
                    chatId = restoreHooks.chatIdProvider()
                    sessionIdBefore = restoreHooks.bindingProvider(chatId).sessionIdOrNull()
                    restoreHooks.startCacSessionUseCase(
                        chatId = chatId,
                        request =
                            CacCreateSessionRequest(
                                environment = environment,
                                project = project,
                                checkpointId = checkpointId,
                            ),
                    )
                    uiState.update { it.copy(chooser = null) }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    handleRestoreFailure(error, checkpointId, chatId, sessionIdBefore)
                } finally {
                    uiState.update { it.copy(isStarting = false) }
                }
            }
    }

    private suspend fun handleRestoreFailure(
        error: Exception,
        checkpointId: String,
        chatId: String?,
        sessionIdBefore: String?,
    ) {
        when (error) {
            is CacRemoteException.CheckpointExpired -> {
                recordRestoreRemoteFailure(error)
                setRestoreFailed(
                    checkpointId = checkpointId,
                    errorCode = "checkpoint_expired",
                    detailMessage = error.detail ?: error.message ?: "Checkpoint expired",
                )
            }
            is CacRemoteException.CheckpointRestoreFailed -> {
                recordRestoreRemoteFailure(error)
                setRestoreFailed(
                    checkpointId = checkpointId,
                    errorCode = "checkpoint_restore_failed",
                    detailMessage = error.detail ?: error.message ?: "Checkpoint restore failed",
                )
            }
            is CacRemoteException -> {
                recordRestoreRemoteFailure(error)
                closeOrRestoreFailed(checkpointId, chatId, sessionIdBefore, cacRemoteExceptionCopy(error))
            }
            else -> {
                restoreHooks.errorHandler.handleChatExceptionalFailure(
                    operationName = ChatOperationNames.CAC_SESSION_START,
                    cause = error,
                    devMessage = RESTORE_DEV_MESSAGE,
                )
                closeOrRestoreFailed(checkpointId, chatId, sessionIdBefore, error.message ?: "Restore failed")
            }
        }
    }

    private suspend fun closeOrRestoreFailed(
        checkpointId: String,
        chatId: String?,
        sessionIdBefore: String?,
        failureDetail: String,
    ) {
        if (persistedNewBinding(chatId, sessionIdBefore)) {
            uiState.update { it.copy(chooser = null) }
        } else {
            setRestoreFailed(
                checkpointId = checkpointId,
                errorCode = "checkpoint_restore_failed",
                detailMessage = failureDetail,
            )
        }
    }

    private fun setRestoreFailed(
        checkpointId: String,
        errorCode: String,
        detailMessage: String,
    ) {
        val current = currentDetail() ?: return
        updateDetail(current.environmentName) {
            it.copy(
                restoreState =
                    CacRestoreStateUi.Failed(
                        checkpointId = checkpointId,
                        errorCode = errorCode,
                        detail = detailMessage,
                    ),
            )
        }
    }

    private fun recordRestoreRemoteFailure(error: CacRemoteException) {
        restoreHooks.errorHandler.handleChatFailure(
            operationName = ChatOperationNames.CAC_SESSION_START,
            userMessage = cacRemoteExceptionCopy(error),
            cause = error,
            devMessage = RESTORE_DEV_MESSAGE,
        )
    }

    /**
     * True only when this restore attempt persisted a new binding for the
     * chat: the stored session changed from the pre-attempt snapshot, so a
     * pre-existing unrelated binding never counts as this attempt's create.
     */
    private suspend fun persistedNewBinding(
        chatId: String?,
        sessionIdBefore: String?,
    ): Boolean {
        if (chatId == null) return false
        val currentSessionId = restoreHooks.bindingProvider(chatId).sessionIdOrNull()
        return currentSessionId != null && currentSessionId != sessionIdBefore
    }

    private fun CacChatBinding?.sessionIdOrNull(): String? = this?.sessionId

    fun loadBranches(
        scope: CoroutineScope,
        environmentName: String,
    ) {
        jobs.branchesLoadJob?.cancel()
        updateDetail(environmentName) { it.copy(branchesState = CacBranchesLoadStateUi.Loading) }
        jobs.branchesLoadJob =
            scope.launch {
                val loaded =
                    when (val result = listCacEnvironmentBranchesUseCase(environmentName)) {
                        is CacEnvironmentResult.Success -> result.value.toBranchesLoadState()
                        else -> null
                    }
                if (loaded == null) {
                    updateDetail(environmentName) { it.copy(branchesState = CacBranchesLoadStateUi.Failed) }
                    return@launch
                }
                val liveNames = loaded.branches.mapTo(hashSetOf()) { it.name }
                updateDetail(environmentName) { current ->
                    val nextBranch =
                        current.selectedBranch?.takeIf { it in liveNames }
                            ?: loaded.defaultBranch?.takeIf { it in liveNames }
                            ?: loaded.branches.firstOrNull()?.name
                    val nextCheckpoints =
                        when (val cp = current.checkpointsState) {
                            is CacCheckpointsLoadStateUi.Loaded -> reconcileUpstreamDeleted(cp, liveNames)
                            else -> cp
                        }
                    current.copy(
                        branchesState = loaded,
                        selectedBranch = nextBranch,
                        checkpointsState = nextCheckpoints,
                    )
                }
            }
    }

    fun loadCheckpoints(
        scope: CoroutineScope,
        environmentName: String,
    ) {
        jobs.checkpointsLoadJob?.cancel()
        updateDetail(environmentName) { it.copy(checkpointsState = CacCheckpointsLoadStateUi.Loading) }
        jobs.checkpointsLoadJob =
            scope.launch {
                val result = listCacSessionCheckpointsUseCase(environment = environmentName)
                val checkpoints = result.getOrNull()
                if (checkpoints == null) {
                    updateDetail(environmentName) { it.copy(checkpointsState = CacCheckpointsLoadStateUi.Failed) }
                    return@launch
                }
                updateDetail(environmentName) { current ->
                    val liveNames =
                        (current.branchesState as? CacBranchesLoadStateUi.Loaded)
                            ?.branches
                            ?.mapTo(hashSetOf()) { it.name }
                    val mapped =
                        mapCheckpointsToLoadState(
                            checkpoints = checkpoints,
                            liveBranchNames = liveNames,
                            nowEpochMs = nowEpochMs(),
                        )
                    val selected =
                        current.selectedCheckpointId?.takeIf { mapped.hasActiveCheckpoint(it) }
                            ?: mapped.groups
                                .asSequence()
                                .flatMap { it.checkpoints.asSequence() }
                                .firstOrNull { !it.isExpired }
                                ?.checkpointId
                    current.copy(
                        checkpointsState = mapped,
                        selectedCheckpointId = selected,
                    )
                }
            }
    }

    private fun currentDetail(): CacChooserStepUi.EnvironmentDetail? =
        uiState.value.chooser?.step as? CacChooserStepUi.EnvironmentDetail

    private fun updateDetail(
        environmentName: String,
        transform: (CacChooserStepUi.EnvironmentDetail) -> CacChooserStepUi.EnvironmentDetail,
    ) {
        uiState.update { state ->
            val chooser = state.chooser ?: return@update state
            val detail = chooser.step as? CacChooserStepUi.EnvironmentDetail ?: return@update state
            if (detail.environmentName != environmentName) return@update state
            state.copy(chooser = chooser.copy(step = transform(detail)))
        }
    }

    private companion object {
        const val RESTORE_DEV_MESSAGE = "Failed to restore CAC session from checkpoint"
    }
}
