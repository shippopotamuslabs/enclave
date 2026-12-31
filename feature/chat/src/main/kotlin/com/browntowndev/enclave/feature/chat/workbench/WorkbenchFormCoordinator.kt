package com.browntowndev.enclave.feature.chat.workbench

import com.browntowndev.enclave.application.usecase.cac.SaveCacEnvironmentDraftUseCase
import com.browntowndev.enclave.core.ui.cac.CacComputeOptionUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentFormErrorUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormUiState
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.update

/**
 * Manual setup form events for the workbench (ENC-1377): field edits and
 * saving the draft through [launchSaveWorkbench], which hands a successful
 * save back via [applyReview].
 */
internal class WorkbenchFormCoordinator(
    private val saveEnvironmentDraft: SaveCacEnvironmentDraftUseCase,
    private val sharedState: WorkbenchSharedState,
    private val scope: CoroutineScope,
    private val applyReview: (CacEnvironmentApprovalSummary) -> Unit,
) {
    fun onNameChange(name: String) = updateForm { it.copy(name = name) }

    fun onSetupScriptChange(script: String) = updateForm { it.copy(setupScript = script) }

    fun onComputeOptionSelected(option: CacComputeOptionUi) = updateForm { it.copy(computeOption = option) }

    fun onCustomVcpuChange(value: String) = updateForm { it.copy(customVcpu = value.filter(Char::isDigit)) }

    fun onCustomRamGbChange(value: String) = updateForm { it.copy(customRamGb = value.filter(Char::isDigit)) }

    fun onSave() {
        val step = sharedState._uiState.value.step as? WorkbenchStepUi.ManualForm ?: return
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
        if (!sharedState.beginOperation(WorkbenchOperation.Saving)) return
        sharedState._uiState.update {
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
                scope = scope,
                step = step,
                form = form,
                computeSpec = computeSpec,
                saveDraft = saveEnvironmentDraft,
                applyReview = { summary -> applyReview(summary) },
                updateForm = ::updateForm,
                reportFailure = { operation, label, error -> sharedState.reportRemoteFailure(operation, label, error) },
                uiState = sharedState._uiState,
                endOperation = sharedState::endOperation,
            ),
        )
    }

    internal fun updateForm(transform: (CacEnvironmentSetupFormUiState) -> CacEnvironmentSetupFormUiState) {
        sharedState._uiState.update { state ->
            val step = state.step as? WorkbenchStepUi.ManualForm ?: return@update state
            state.copy(step = step.copy(form = transform(step.form)))
        }
    }
}
