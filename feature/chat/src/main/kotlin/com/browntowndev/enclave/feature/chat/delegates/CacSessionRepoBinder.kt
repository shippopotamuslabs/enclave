package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.cac.BindCacEnvironmentRepoUseCase
import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.core.ui.cac.cacRemoteExceptionCopy
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.deriveEnvironmentName
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import com.browntowndev.enclave.feature.chat.ChatOperationNames
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.handleChatFailure
import com.browntowndev.enclave.feature.chat.toEnvironmentRowUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Repo-picker bind flow owned by [CacSessionCoordinator] (ENC-1130):
 * selecting an already-bound environment, or creating and binding a
 * derived-name environment for a freshly picked repo.
 */
internal class CacSessionRepoBinder(
    private val uiState: MutableStateFlow<CacSessionUiState>,
    private val jobs: CacSessionChooserJobs,
    private val bindCacEnvironmentRepoUseCase: BindCacEnvironmentRepoUseCase,
    private val errorHandler: ViewModelErrorHandler,
) {
    fun selectExistingEnvironment(
        environmentName: String,
        repo: String,
    ) {
        updateChooser {
            it.toBrowseStep().copy(
                selectedEnvironment = environmentName,
                project = repo,
                justAddedEnvironment = null,
            )
        }
    }

    fun bindPickedRepo(
        scope: CoroutineScope,
        repo: String,
    ) {
        val name = deriveEnvironmentName(repo)
        jobs.bindJob?.cancel()
        updateChooser { it.withPickerBinding(CacChooserStepUi.RepoPicker.BindState.Binding) }
        jobs.bindJob =
            scope.launch {
                when (val result = bindCacEnvironmentRepoUseCase(name, repo)) {
                    is CacEnvironmentResult.Success -> applyBindSuccess(repo, result.value.toEnvironmentRowUi())
                    else -> applyBindFailure(repo, result)
                }
            }
    }

    private fun updateChooser(transform: (CacSessionChooserUiState) -> CacSessionChooserUiState) {
        uiState.update { state -> state.chooser?.let { state.copy(chooser = transform(it)) } ?: state }
    }

    private fun applyBindSuccess(
        repo: String,
        row: WorkbenchEnvironmentRowUi,
    ) {
        uiState.update { state ->
            val current = state.chooser ?: return@update state
            if (!current.isPickerBindingRepo(repo)) {
                state.copy(chooser = current.clearedPickerBinding())
            } else {
                state.copy(
                    chooser =
                        current.toBrowseStep().copy(
                            environments = current.withBoundRow(row),
                            selectedEnvironment = row.name,
                            project = repo,
                            justAddedEnvironment = row.name,
                        ),
                )
            }
        }
    }

    private fun applyBindFailure(
        repo: String,
        result: CacEnvironmentResult<*>,
    ) {
        val stillCurrent = uiState.value.chooser?.isPickerBindingRepo(repo) == true
        uiState.update { state ->
            val current = state.chooser ?: return@update state
            if (!current.isPickerBindingRepo(repo)) {
                state.copy(chooser = current.clearedPickerBinding())
            } else {
                state.copy(
                    chooser =
                        current.withPickerBinding(
                            CacChooserStepUi.RepoPicker.BindState.Failed,
                        ),
                )
            }
        }
        if (stillCurrent && result is CacEnvironmentResult.RemoteFailure) {
            reportBindFailure(result)
        }
    }

    private fun reportBindFailure(result: CacEnvironmentResult.RemoteFailure) {
        errorHandler.handleChatFailure(
            operationName = ChatOperationNames.CAC_ENVIRONMENT_BIND,
            userMessage = cacRemoteExceptionCopy(result.error),
            cause = result.error,
            devMessage = "Failed to bind CAC environment repo",
        )
    }
}
