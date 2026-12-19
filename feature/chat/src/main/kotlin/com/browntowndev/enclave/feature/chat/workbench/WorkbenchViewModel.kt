package com.browntowndev.enclave.feature.chat.workbench

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.cac.ApproveCacEnvironmentUseCase
import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.application.usecase.cac.GetCacEnvironmentForApprovalUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.SaveCacEnvironmentDraftUseCase
import com.browntowndev.enclave.core.ui.cac.CacComputeOptionUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentFormErrorUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewUiState
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentValidationError
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal const val WORKBENCH_LOAD_FAILED_COPY = "Could not load your repositories. Try again."
internal const val WORKBENCH_SAVE_FAILED_COPY = "Could not save the environment. Try again."
internal const val WORKBENCH_REVIEW_LOAD_FAILED_COPY = "Could not load this environment. Try again."
internal const val WORKBENCH_REVIEW_NOT_FOUND_COPY = "This environment no longer exists."
internal const val WORKBENCH_APPROVE_FAILED_COPY = "Could not approve the environment. Try again."
internal const val WORKBENCH_REVISION_CHANGED_COPY =
    "The environment changed after you opened this review. Review the current version and approve again."

/** Which workbench surface is showing (ENC-814). */
enum class WorkbenchStepUi {
    Setup,
    ManualForm,
    Review,
}

/** Presentation state for the workbench screen (ENC-814). Plain UI types only. */
@Immutable
data class WorkbenchUiState(
    val repoPicker: GitHubRepoPickerUiState = GitHubRepoPickerUiState.Loading,
    val selectedRepository: String? = null,
    val step: WorkbenchStepUi = WorkbenchStepUi.Setup,
    val form: CacEnvironmentSetupFormUiState = CacEnvironmentSetupFormUiState(),
    val review: CacEnvironmentReviewUiState? = null,
    val reviewErrorMessage: String? = null,
)

/** One-shot workbench events (ENC-814). */
sealed interface WorkbenchEvent {
    /** The user picked "Set up with agent": hand off to chat for [repoSlug]. */
    data class NavigateToChat(val repoSlug: String) : WorkbenchEvent
}

/**
 * Workbench state holder (ENC-814): repository list from the GitHub
 * connection use case, manual save and approval through the Slice 1
 * environment management use cases. Domain models are mapped to
 * presentation types here; the reviewed revision token never reaches
 * the UI state.
 */
@HiltViewModel
class WorkbenchViewModel
    @Inject
    constructor(
        private val getGitHubConnection: GetGitHubConnectionUseCase,
        private val saveEnvironmentDraft: SaveCacEnvironmentDraftUseCase,
        private val getEnvironmentForApproval: GetCacEnvironmentForApprovalUseCase,
        private val approveEnvironment: ApproveCacEnvironmentUseCase,
    ) : ViewModel() {
        private val mutableUiState = MutableStateFlow(WorkbenchUiState())
        val uiState: StateFlow<WorkbenchUiState> = mutableUiState.asStateFlow()

        private val mutableEvents = Channel<WorkbenchEvent>(Channel.BUFFERED)
        val events: Flow<WorkbenchEvent> = mutableEvents.receiveAsFlow()

        private var pendingRevisionToken: String? = null
        private var operationInFlight = false

        init {
            loadRepositories()
        }

        fun loadRepositories() {
            if (operationInFlight) return
            operationInFlight = true
            mutableUiState.update { it.copy(repoPicker = GitHubRepoPickerUiState.Loading) }
            viewModelScope.launch {
                try {
                    when (val result = getGitHubConnection()) {
                        is GitHubConnectionResult.Success ->
                            mutableUiState.update { state ->
                                when (val connection = result.value) {
                                    GitHubConnectionState.Disconnected ->
                                        state.copy(repoPicker = GitHubRepoPickerUiState.Disconnected())
                                    is GitHubConnectionState.Connected ->
                                        state.copy(
                                            repoPicker =
                                                if (connection.repositories.isEmpty()) {
                                                    GitHubRepoPickerUiState.Empty
                                                } else {
                                                    GitHubRepoPickerUiState.Ready(connection.repositories)
                                                },
                                            selectedRepository =
                                                state.selectedRepository
                                                    ?.takeIf { it in connection.repositories },
                                        )
                                }
                            }
                        is GitHubConnectionResult.Failure ->
                            mutableUiState.update {
                                it.copy(repoPicker = GitHubRepoPickerUiState.Failed(WORKBENCH_LOAD_FAILED_COPY))
                            }
                    }
                } finally {
                    operationInFlight = false
                }
            }
        }

        fun onRepositorySelected(repository: String) {
            mutableUiState.update { it.copy(selectedRepository = repository) }
        }

        fun onSetupWithAgent() {
            val repository = mutableUiState.value.selectedRepository ?: return
            viewModelScope.launch { mutableEvents.send(WorkbenchEvent.NavigateToChat(repository)) }
        }

        fun onManualConfigure() {
            if (mutableUiState.value.selectedRepository == null) return
            mutableUiState.update { it.copy(step = WorkbenchStepUi.ManualForm) }
        }

        fun onBackToSetup() {
            mutableUiState.update { it.copy(step = WorkbenchStepUi.Setup) }
        }

        fun onNameChange(name: String) = updateForm { it.copy(name = name) }

        fun onSetupScriptChange(script: String) = updateForm { it.copy(setupScript = script) }

        fun onComputeOptionSelected(option: CacComputeOptionUi) = updateForm { it.copy(computeOption = option) }

        fun onCustomVcpuChange(value: String) = updateForm { it.copy(customVcpu = value.filter(Char::isDigit)) }

        fun onCustomRamGbChange(value: String) = updateForm { it.copy(customRamGb = value.filter(Char::isDigit)) }

        fun onSave() {
            val state = mutableUiState.value
            if (state.form.isSaving) return
            val computeSpec = state.form.toComputeSpecOrNull()
            if (computeSpec == null) {
                updateForm {
                    it.copy(errors = it.errors + CacEnvironmentFormErrorUi.InvalidCustomCompute)
                }
                return
            }
            updateForm { it.copy(isSaving = true, errors = emptyList(), saveErrorMessage = null) }
            viewModelScope.launch {
                val draft =
                    CacEnvironmentDraft(
                        name = state.form.name,
                        repoSlug = state.selectedRepository.orEmpty(),
                        computeSpec = computeSpec,
                        setupScript = state.form.setupScript,
                    )
                when (val result = saveEnvironmentDraft(draft)) {
                    is CacEnvironmentResult.Success -> {
                        pendingRevisionToken = result.value.revisionToken
                        mutableUiState.update {
                            it.copy(
                                step = WorkbenchStepUi.Review,
                                form = it.form.copy(isSaving = false),
                                review = result.value.toReviewUiState(),
                                reviewErrorMessage = null,
                            )
                        }
                    }
                    is CacEnvironmentResult.Invalid ->
                        updateForm {
                            it.copy(
                                isSaving = false,
                                errors = result.errors.map { error -> error.toUi() },
                            )
                        }
                    else ->
                        updateForm {
                            it.copy(isSaving = false, saveErrorMessage = WORKBENCH_SAVE_FAILED_COPY)
                        }
                }
            }
        }

        /** Deep-link entry: load the review surface for [environmentName]. */
        fun openReview(environmentName: String) {
            viewModelScope.launch {
                when (val result = getEnvironmentForApproval(environmentName)) {
                    is CacEnvironmentResult.Success -> {
                        pendingRevisionToken = result.value.revisionToken
                        mutableUiState.update {
                            it.copy(
                                step = WorkbenchStepUi.Review,
                                review = result.value.toReviewUiState(),
                                reviewErrorMessage = null,
                            )
                        }
                    }
                    CacEnvironmentResult.NotFound ->
                        mutableUiState.update {
                            it.copy(
                                step = WorkbenchStepUi.Review,
                                review = null,
                                reviewErrorMessage = WORKBENCH_REVIEW_NOT_FOUND_COPY,
                            )
                        }
                    else ->
                        mutableUiState.update {
                            it.copy(
                                step = WorkbenchStepUi.Review,
                                review = null,
                                reviewErrorMessage = WORKBENCH_REVIEW_LOAD_FAILED_COPY,
                            )
                        }
                }
            }
        }

        fun onApprove() {
            val state = mutableUiState.value
            val review = state.review ?: return
            val token = pendingRevisionToken ?: return
            if (review.isApproving) return
            mutableUiState.update { it.copy(review = review.copy(isApproving = true, errorMessage = null)) }
            viewModelScope.launch {
                when (val result = approveEnvironment(review.name, token)) {
                    is CacEnvironmentResult.Success -> {
                        pendingRevisionToken = result.value.revisionToken
                        mutableUiState.update {
                            it.copy(review = result.value.toReviewUiState())
                        }
                    }
                    CacEnvironmentResult.RevisionMismatch -> {
                        mutableUiState.update {
                            it.copy(
                                review =
                                    review.copy(
                                        isApproving = false,
                                        errorMessage = WORKBENCH_REVISION_CHANGED_COPY,
                                    ),
                            )
                        }
                        openReview(review.name)
                    }
                    else ->
                        mutableUiState.update {
                            it.copy(
                                review =
                                    review.copy(
                                        isApproving = false,
                                        errorMessage = WORKBENCH_APPROVE_FAILED_COPY,
                                    ),
                            )
                        }
                }
            }
        }

        private fun updateForm(transform: (CacEnvironmentSetupFormUiState) -> CacEnvironmentSetupFormUiState) {
            mutableUiState.update { it.copy(form = transform(it.form)) }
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

internal fun CacEnvironmentApprovalSummary.toReviewUiState(): CacEnvironmentReviewUiState =
    CacEnvironmentReviewUiState(
        name = name,
        repoSlug = repoSlug,
        computeLabel =
            when (computeSpec) {
                CacComputeSpec.Small -> "Small"
                CacComputeSpec.Medium -> "Medium"
                CacComputeSpec.Large -> "Large"
                is CacComputeSpec.Custom -> "Custom"
            },
        computeDetail = "${computeSpec.vcpu} vCPU, ${computeSpec.ramGb} GB RAM",
        setupScript = setupScript,
        scriptHash = scriptHash,
        status =
            when (status) {
                CacEnvironmentStatus.DRAFT -> CacEnvironmentReviewStatusUi.Draft
                CacEnvironmentStatus.PENDING_APPROVAL -> CacEnvironmentReviewStatusUi.PendingApproval
                CacEnvironmentStatus.APPROVED -> CacEnvironmentReviewStatusUi.Approved
                CacEnvironmentStatus.PUBLISHING -> CacEnvironmentReviewStatusUi.Publishing
                CacEnvironmentStatus.PUBLISHED -> CacEnvironmentReviewStatusUi.Published
                CacEnvironmentStatus.UNKNOWN -> CacEnvironmentReviewStatusUi.Unknown
            },
    )
