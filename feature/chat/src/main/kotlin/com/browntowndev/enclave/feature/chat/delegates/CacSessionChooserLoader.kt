package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentsUseCase
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.cac.toRepoPickerUiState
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import com.browntowndev.enclave.feature.chat.ChatOperationNames
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.toReviewStatusUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun savedEnvironmentRows(savedEnvironment: String): List<WorkbenchEnvironmentRowUi> =
    listOfNotNull(savedEnvironment.takeIf { it.isNotBlank() }?.let { WorkbenchEnvironmentRowUi(name = it) })

internal fun CacEnvironmentInfo.toRowUi() =
    WorkbenchEnvironmentRowUi(
        name = name,
        repoSlug = repoSlug,
        status = status.toReviewStatusUi(),
        version = version.takeIf { it > 0 },
        checkpointRef = checkpointRef,
    )

internal fun CacSessionChooserUiState.withEnvironments(
    result: Result<List<CacEnvironmentInfo>>,
    savedEnvironment: String,
): CacSessionChooserUiState {
    val environments = result.getOrNull()
    if (environments == null) {
        val rows = savedEnvironmentRows(savedEnvironment)
        return copy(
            isLoadingEnvironments = false,
            environments = rows,
            selectedEnvironment = rows.firstOrNull()?.name.orEmpty(),
            envLoadFailed = true,
        )
    }
    val options =
        environments.map { it.toRowUi() }.ifEmpty {
            savedEnvironmentRows(savedEnvironment)
        }
    return copy(
        isLoadingEnvironments = false,
        environments = options,
        selectedEnvironment =
            options.firstOrNull { it.name == selectedEnvironment }?.name ?: options.firstOrNull()?.name.orEmpty(),
        envLoadFailed = false,
    )
}

/**
 * Chooser data loading owned by [CacSessionCoordinator]: environment rows
 * (sheet-open and ENC-1146 retry) and the GitHub repo picker state. The
 * saved-default environment comes from the coordinator's settings flow
 * through the `savedEnvironment` argument.
 */
internal class CacSessionChooserLoader(
    private val uiState: MutableStateFlow<CacSessionUiState>,
    private val jobs: CacSessionChooserJobs,
    private val listCacEnvironmentsUseCase: ListCacEnvironmentsUseCase,
    private val getGitHubConnectionUseCase: GetGitHubConnectionUseCase,
    private val actionRunner: CacActionRunner,
    private val gateTracer: CacSessionGateTracer,
) {
    /**
     * Environment load for the chooser: a no-op while a load is already
     * running. The job is retained in [jobs] so dismiss/reopen/chat-switch/
     * access-loss can cancel it instead of letting a stale completion land
     * in the new chooser.
     */
    fun loadEnvironments(scope: CoroutineScope, savedEnvironment: String) {
        uiState.value.chooser ?: return
        if (jobs.envLoadJob?.isActive == true) return
        uiState.update { state ->
            state.chooser?.let { current ->
                state.copy(chooser = current.copy(isLoadingEnvironments = true, envLoadFailed = false))
            } ?: state
        }
        jobs.envLoadJob =
            actionRunner.launch(
                launchCacActionArgs = LaunchCacActionArgs(
                    scope = scope,
                    operationName = "chat.cac.environments.load",
                    message = "Failed to load CAC environments",
                    userMessage = { "Connection test failed" },
                    onError = {
                        uiState.update { state ->
                            state.chooser?.let { current ->
                                val rows = savedEnvironmentRows(savedEnvironment)
                                state.copy(
                                    chooser =
                                        current.copy(
                                            isLoadingEnvironments = false,
                                            environments = rows,
                                            selectedEnvironment = rows.firstOrNull()?.name.orEmpty(),
                                            envLoadFailed = true,
                                        ),
                                )
                            } ?: state
                        }
                        gateTracer.emitSessionGateTrace(DecisionTracePoint.GATE_EXIT)
                    },
                ),
            ) {
                val result = listCacEnvironmentsUseCase()
                uiState.update { state ->
                    state.chooser?.let { current ->
                        state.copy(chooser = current.withEnvironments(result, savedEnvironment))
                    } ?: state
                }
                gateTracer.emitSessionGateTrace(DecisionTracePoint.GATE_EXIT)
            }
    }

    fun loadRepositories(scope: CoroutineScope, savedProject: String) {
        jobs.repoLoadJob?.cancel()
        jobs.repoLoadJob = scope.launch {
            val picker =
                try {
                    getGitHubConnectionUseCase().toRepoPickerUiState()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    actionRunner.reportExceptionalFailure(
                        operationName = ChatOperationNames.CAC_REPOSITORIES_LOAD,
                        cause = error,
                        devMessage = "CAC repo picker load failed (" + error.javaClass.simpleName + ")",
                    )
                    GitHubRepoPickerUiState.Failed()
                }
            uiState.update { state ->
                state.chooser?.let { chooser ->
                    val stale = picker is GitHubRepoPickerUiState.Ready && chooser.project !in picker.repositories
                    val project = if (stale) savedProject.takeIf { it in picker.repositories }.orEmpty() else chooser.project
                    state.copy(chooser = chooser.copy(repoPicker = picker, project = project))
                } ?: state
            }
        }
    }
}
