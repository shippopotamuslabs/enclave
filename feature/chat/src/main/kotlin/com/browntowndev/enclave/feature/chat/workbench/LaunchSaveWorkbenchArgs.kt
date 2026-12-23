package com.browntowndev.enclave.feature.chat.workbench

import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.application.usecase.cac.SaveCacEnvironmentDraftUseCase
import com.browntowndev.enclave.core.ui.cac.CacComputeOptionUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentFormErrorUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentValidationError
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.feature.chat.toReviewStatusUi
import com.browntowndev.enclave.feature.chat.toUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class LaunchSaveWorkbenchArgs(
    val scope: kotlinx.coroutines.CoroutineScope,
    val step: WorkbenchStepUi.ManualForm,
    val form: CacEnvironmentSetupFormUiState,
    val computeSpec: CacComputeSpec,
    val saveDraft: SaveCacEnvironmentDraftUseCase,
    val applyReview: (CacEnvironmentApprovalSummary) -> Unit,
    val updateForm: ((CacEnvironmentSetupFormUiState) -> CacEnvironmentSetupFormUiState) -> Unit,
    val reportFailure: (String, String, CacRemoteException) -> Unit,
    val uiState: MutableStateFlow<WorkbenchUiState>,
    val endOperation: (WorkbenchOperation) -> Unit,
)

internal fun launchSaveWorkbench(
    launchSaveWorkbenchArgs: LaunchSaveWorkbenchArgs,
) {
    launchSaveWorkbenchArgs.scope.launch {
        try {
            val draft =
                CacEnvironmentDraft(
                    name = launchSaveWorkbenchArgs.form.name,
                    repoSlug = launchSaveWorkbenchArgs.step.selectedRepository,
                    computeSpec = launchSaveWorkbenchArgs.computeSpec,
                    setupScript = launchSaveWorkbenchArgs.form.setupScript,
                )
            when (val result = launchSaveWorkbenchArgs.saveDraft(draft)) {
                is CacEnvironmentResult.Success -> launchSaveWorkbenchArgs.applyReview(result.value)
                is CacEnvironmentResult.Invalid ->
                    launchSaveWorkbenchArgs.updateForm {
                        it.copy(
                            isSaving = false,
                            errors = result.errors.map { error -> error.toUi() },
                        )
                    }
                else -> {
                    (result as? CacEnvironmentResult.RemoteFailure)?.let { failure ->
                        launchSaveWorkbenchArgs.reportFailure(WORKBENCH_SAVE_OPERATION, "Workbench save failed", failure.error)
                    }
                    launchSaveWorkbenchArgs.uiState.update { state ->
                        val current = state.step as? WorkbenchStepUi.ManualForm ?: return@update state
                        state.copy(
                            step =
                                current.copy(
                                    form = current.form.copy(isSaving = false),
                                    message = WorkbenchMessageUi.SaveFailed,
                                ),
                        )
                    }
                }
            }
        } finally {
            launchSaveWorkbenchArgs.endOperation(WorkbenchOperation.Saving)
        }
    }
}

internal fun CacEnvironmentSetupFormUiState.toComputeSpecOrNull(): CacComputeSpec? =
    when (computeOption) {
        CacComputeOptionUi.Small -> CacComputeSpec.Small
        CacComputeOptionUi.Medium -> CacComputeSpec.Medium
        CacComputeOptionUi.Large -> CacComputeSpec.Large
        CacComputeOptionUi.Custom -> {
            val vcpu = customVcpu.toIntOrNull()?.takeIf { it > 0 }
            val ramGb = customRamGb.toIntOrNull()?.takeIf { it > 0 }
            if (vcpu != null && ramGb != null) {
                CacComputeSpec.Custom(vcpu = vcpu, ramGb = ramGb)
            } else {
                null
            }
        }
    }

internal fun CacEnvironmentValidationError.toUi(): CacEnvironmentFormErrorUi =
    when (this) {
        CacEnvironmentValidationError.BLANK_NAME -> CacEnvironmentFormErrorUi.BlankName
        CacEnvironmentValidationError.INVALID_REPO_SLUG -> CacEnvironmentFormErrorUi.InvalidRepository
        CacEnvironmentValidationError.BLANK_SETUP_SCRIPT -> CacEnvironmentFormErrorUi.BlankSetupScript
    }

/** Maps a domain summary to review presentation fields: enums and raw numbers only, no display copy. */
internal fun CacEnvironmentApprovalSummary.toReviewUi(): WorkbenchReviewUi =
    when (this) {
        is CacEnvironmentApprovalSummary.Daemon ->
            WorkbenchReviewUi(
                name = name,
                repoSlug = repoSlug,
                computeOption = null,
                vcpu = null,
                ramGb = null,
                setupScript = setupScript,
                scriptHash = scriptHash,
                status = status.toReviewStatusUi(),
                scriptRevision = scriptRevision,
                version = version,
                checkpointRef = checkpointRef,
                publishError = publishError,
            )
        is CacEnvironmentApprovalSummary.LocalDraft ->
            WorkbenchReviewUi(
                name = name,
                repoSlug = repoSlug,
                computeOption =
                    when (computeSpec) {
                        CacComputeSpec.Small -> CacComputeOptionUi.Small
                        CacComputeSpec.Medium -> CacComputeOptionUi.Medium
                        CacComputeSpec.Large -> CacComputeOptionUi.Large
                        is CacComputeSpec.Custom -> CacComputeOptionUi.Custom
                    },
                vcpu = computeSpec.vcpu,
                ramGb = computeSpec.ramGb,
                setupScript = setupScript,
                scriptHash = "",
                status = CacEnvironmentReviewStatusUi.Draft,
            )
    }

/**
 * A daemon refetch may omit repoSlug/setupScript (ENC-1132); blank fields fall
 * back to the review the user already saw, per-field.
 */
internal fun CacEnvironmentApprovalSummary.preservingBlankFields(
    fallback: WorkbenchReviewUi,
): CacEnvironmentApprovalSummary =
    if (this is CacEnvironmentApprovalSummary.Daemon && (repoSlug.isBlank() || setupScript.isBlank())) {
        copy(
            repoSlug = repoSlug.ifBlank { fallback.repoSlug },
            setupScript = setupScript.ifBlank { fallback.setupScript },
        )
    } else {
        this
    }

/** Rebuilds the local compute spec from a local-draft review (ENC-1132). */
internal fun WorkbenchReviewUi.toComputeSpecOrNull(): CacComputeSpec? =
    when (computeOption) {
        CacComputeOptionUi.Small -> CacComputeSpec.Small
        CacComputeOptionUi.Medium -> CacComputeSpec.Medium
        CacComputeOptionUi.Large -> CacComputeSpec.Large
        CacComputeOptionUi.Custom ->
            if (vcpu != null && ramGb != null) {
                CacComputeSpec.Custom(vcpu = vcpu, ramGb = ramGb)
            } else {
                null
            }
        null -> null
    }

internal fun WorkbenchViewModel.setupStep(): WorkbenchStepUi.Setup =
    mutableUiStateFlow().value.step as? WorkbenchStepUi.Setup ?: WorkbenchStepUi.Setup()

internal fun WorkbenchViewModel.showRepoPickerLoading() {
    mutableUiStateFlow().update { state ->
        val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
        state.copy(step = setup.copy(repoPicker = GitHubRepoPickerUiState.Loading))
    }
}

internal fun WorkbenchViewModel.applyConnectionResult(result: GitHubConnectionResult<GitHubConnectionState>) {
    when (result) {
        is GitHubConnectionResult.Success -> applyConnectionState(result.value)
        is GitHubConnectionResult.Failure -> applyConnectionFailure()
    }
}

internal fun WorkbenchViewModel.applyConnectionState(connection: GitHubConnectionState) {
    mutableUiStateFlow().update { state ->
        val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
        state.copy(step = setupStepForConnection(setup, connection))
    }
}
