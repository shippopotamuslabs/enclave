package com.browntowndev.enclave.feature.chat.workbench

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.cac.ApproveCacEnvironmentUseCase
import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.application.usecase.cac.GetCacEnvironmentForApprovalUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentSummariesUseCase
import com.browntowndev.enclave.application.usecase.cac.PublishCacEnvironmentUseCase
import com.browntowndev.enclave.application.usecase.cac.SaveCacEnvironmentDraftUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.ui.cac.CacComputeOptionUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentFormErrorUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.cac.isValidGitHubConnectUrl
import com.browntowndev.enclave.core.ui.cac.reportCacFailure
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.toEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.toUi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Setup-form events split out of [WorkbenchViewModel] so the class stays under the TooManyFunctions threshold (ENC-943).
 */

fun WorkbenchViewModel.onRepositorySelected(repository: String) {
    mutableUiStateFlow().update { state ->
        val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
        state.copy(step = setup.copy(selectedRepository = repository))
    }
}

fun WorkbenchViewModel.onSetupWithAgent() {
    val repository = setupStep().selectedRepository ?: return
    vmScope.launch { _events.send(WorkbenchEvent.NavigateToChat(repository)) }
}

fun WorkbenchViewModel.onManualConfigure() {
    val repository = setupStep().selectedRepository ?: return
    mutableUiStateFlow().update { it.copy(step = WorkbenchStepUi.ManualForm(selectedRepository = repository)) }
}

fun WorkbenchViewModel.onBackToSetup() {
    stopPolling()
    mutableUiStateFlow().update { state ->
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

fun WorkbenchViewModel.onNameChange(name: String) = updateForm { it.copy(name = name) }

fun WorkbenchViewModel.onSetupScriptChange(script: String) = updateForm { it.copy(setupScript = script) }

fun WorkbenchViewModel.onComputeOptionSelected(option: CacComputeOptionUi) = updateForm { it.copy(computeOption = option) }

fun WorkbenchViewModel.onCustomVcpuChange(value: String) = updateForm { it.copy(customVcpu = value.filter(Char::isDigit)) }

fun WorkbenchViewModel.onCustomRamGbChange(value: String) = updateForm { it.copy(customRamGb = value.filter(Char::isDigit)) }

fun WorkbenchViewModel.onSave() {
    val step = mutableUiStateFlow().value.step as? WorkbenchStepUi.ManualForm ?: return
    val form = step.form
    val computeSpec = form.toComputeSpecOrNull()
    if (computeSpec == null) {
        updateForm {
            it.copy(
                errors =
                    it.errors.filterNot { error -> error == CacEnvironmentFormErrorUi.InvalidCustomCompute } +
                        CacEnvironmentFormErrorUi.InvalidCustomCompute,
            )
        }
        return
    }
    if (!beginOperation(WorkbenchOperation.Saving)) return
    mutableUiStateFlow().update {
        it.copy(
            step =
                step.copy(
                    form = form.copy(isSaving = true, errors = emptyList(), saveErrorMessage = null),
                    message = null,
                ),
        )
    }
    launchSaveWorkbench(
        launchSaveWorkbenchArgs = LaunchSaveWorkbenchArgs(
            scope = vmScope,
            step = step,
            form = form,
            computeSpec = computeSpec,
            saveDraft = saveEnvironmentDraft,
            applyReview = { summary -> applyReview(summary) },
            updateForm = ::updateForm,
            reportFailure = { operation, label, error -> reportRemoteFailure(operation, label, error) },
            uiState = mutableUiStateFlow(),
            endOperation = ::endOperation,
        ),
    )
}
