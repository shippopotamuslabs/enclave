package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.core.ui.cac.cacRemoteExceptionCopy
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.ChatOperationNames
import com.browntowndev.enclave.feature.chat.handleChatFailure
import kotlinx.coroutines.flow.update

internal fun CacSessionCoordinator.applyBindSuccess(
    repo: String,
    row: WorkbenchEnvironmentRowUi,
) {
    _uiState.update { state ->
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

internal fun CacSessionCoordinator.applyBindFailure(
    repo: String,
    result: CacEnvironmentResult<*>,
) {
    val stillCurrent = _uiState.value.chooser?.isPickerBindingRepo(repo) == true
    _uiState.update { state ->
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

internal fun CacSessionCoordinator.reportBindFailure(result: CacEnvironmentResult.RemoteFailure) {
    errorHandler.handleChatFailure(
        operationName = ChatOperationNames.CAC_ENVIRONMENT_BIND,
        userMessage = cacRemoteExceptionCopy(result.error),
        cause = result.error,
        devMessage = "Failed to bind CAC environment repo",
    )
}
