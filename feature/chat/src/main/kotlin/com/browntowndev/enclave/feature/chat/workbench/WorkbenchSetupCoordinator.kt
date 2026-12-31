package com.browntowndev.enclave.feature.chat.workbench

import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentSummariesUseCase
import com.browntowndev.enclave.feature.chat.toEnvironmentRowUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Setup-step selection and the environment list load for the workbench
 * (ENC-1377, ENC-1132): repository selection, navigation into the agent
 * and manual-form paths, back-to-setup, and loading environment rows in
 * its own job alongside the repository load.
 */
internal class WorkbenchSetupCoordinator(
    private val listEnvironments: ListCacEnvironmentSummariesUseCase,
    private val sharedState: WorkbenchSharedState,
    private val pollingCoordinator: WorkbenchPollingCoordinator,
    private val scope: CoroutineScope,
    private val loadRepositories: () -> Unit,
) {
    private var environmentListJob: Job? = null

    fun onRepositorySelected(repository: String) {
        sharedState._uiState.update { state ->
            val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
            state.copy(step = setup.copy(selectedRepository = repository))
        }
    }

    fun onSetupWithAgent() {
        val repository = sharedState.setupStep().selectedRepository ?: return
        scope.launch { sharedState._events.send(WorkbenchEvent.NavigateToChat(repository)) }
    }

    fun onManualConfigure() {
        val repository = sharedState.setupStep().selectedRepository ?: return
        sharedState._uiState.update { it.copy(step = WorkbenchStepUi.ManualForm(selectedRepository = repository)) }
    }

    fun onBackToSetup() {
        pollingCoordinator.stopPolling()
        sharedState._uiState.update { state ->
            when (val step = state.step) {
                is WorkbenchStepUi.ManualForm ->
                    state.copy(step = WorkbenchStepUi.Setup(selectedRepository = step.selectedRepository))
                is WorkbenchStepUi.Review, is WorkbenchStepUi.ReviewFailed ->
                    state.copy(step = WorkbenchStepUi.Setup())
                is WorkbenchStepUi.Setup -> state
            }
        }
        loadRepositories()
    }

    /**
     * Setup environment list load (ENC-1132): runs in its own job alongside
     * the repository load so a failure in either list never clobbers the other.
     */
    internal fun loadEnvironmentList() {
        environmentListJob?.cancel()
        sharedState._uiState.update { state ->
            val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
            state.copy(step = setup.copy(environments = WorkbenchEnvironmentListUiState.Loading))
        }
        environmentListJob =
            scope.launch {
                when (val result = listEnvironments()) {
                    is CacEnvironmentResult.Success -> {
                        val rows = result.value.map { it.toEnvironmentRowUi() }
                        sharedState._uiState.update { state ->
                            val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
                            state.copy(
                                step = setup.copy(environments = WorkbenchEnvironmentListUiState.Ready(rows)),
                            )
                        }
                        pollingCoordinator.maybeStartPolling()
                    }
                    else -> {
                        (result as? CacEnvironmentResult.RemoteFailure)?.let { failure ->
                            sharedState.reportRemoteFailure(
                                WORKBENCH_ENVIRONMENTS_LOAD_OPERATION,
                                "Workbench environment list load failed",
                                failure.error,
                            )
                        }
                        sharedState._uiState.update { state ->
                            val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
                            state.copy(
                                step = setup.copy(environments = WorkbenchEnvironmentListUiState.Failed()),
                            )
                        }
                    }
                }
            }
    }
}
