package com.browntowndev.enclave.feature.chat.workbench

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.cac.ApproveCacEnvironmentUseCase
import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.application.usecase.cac.GetCacEnvironmentForApprovalUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.SaveCacEnvironmentDraftUseCase
import com.browntowndev.enclave.core.ui.cac.CacComputeOptionUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentFormErrorUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewUiState
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.cac.isValidGitHubConnectUrl
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentValidationError
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** User-facing workbench messages (ENC-814): the route resolves these to string resources. */
enum class WorkbenchMessageUi {
    SaveFailed,
    ReviewLoadFailed,
    ReviewNotFound,
    ApproveFailed,
    RevisionChanged,
}

/** The workbench step, with the state each step owns (ENC-814). */
sealed interface WorkbenchStepUi {
    data object Setup : WorkbenchStepUi

    data class ManualForm(
        val form: CacEnvironmentSetupFormUiState,
        val message: WorkbenchMessageUi? = null,
    ) : WorkbenchStepUi

    data class Review(
        val review: CacEnvironmentReviewUiState?,
        val computeOption: CacComputeOptionUi? = null,
        val message: WorkbenchMessageUi? = null,
    ) : WorkbenchStepUi
}

/** Presentation state for the workbench screen (ENC-814). Plain UI types only. */
@Immutable
data class WorkbenchUiState(
    val repoPicker: GitHubRepoPickerUiState = GitHubRepoPickerUiState.Loading,
    val selectedRepository: String? = null,
    val step: WorkbenchStepUi = WorkbenchStepUi.Setup,
)

/** One-shot workbench events (ENC-814). */
sealed interface WorkbenchEvent {
    /** The user picked "Set up with agent": hand off to chat for [repoSlug]. */
    data class NavigateToChat(val repoSlug: String) : WorkbenchEvent
}

private enum class WorkbenchOperation {
    LoadingRepositories,
    Saving,
    LoadingReview,
    Approving,
}

/**
 * Workbench state holder (ENC-814): repository list from the GitHub
 * connection use case, manual save and approval through the Slice 1
 * environment management use cases. Domain models are mapped to
 * presentation types here; the reviewed revision token never reaches
 * the UI state. One [activeOperation] guard serializes every async
 * operation; the per-step loading flags derive from it.
 */
@HiltViewModel
class WorkbenchViewModel
    @Inject
    constructor(
        private val getGitHubConnection: GetGitHubConnectionUseCase,
        private val getGitHubConnectUrl: GetGitHubConnectUrlUseCase,
        private val saveEnvironmentDraft: SaveCacEnvironmentDraftUseCase,
        private val getEnvironmentForApproval: GetCacEnvironmentForApprovalUseCase,
        private val approveEnvironment: ApproveCacEnvironmentUseCase,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(WorkbenchUiState())
        val uiState: StateFlow<WorkbenchUiState> = _uiState.asStateFlow()

        private val _events = Channel<WorkbenchEvent>(Channel.BUFFERED)
        val events: Flow<WorkbenchEvent> = _events.receiveAsFlow()

        private var pendingRevisionToken: String? = null
        private var activeOperation: WorkbenchOperation? = null
        private var reviewJob: Job? = null

        init {
            loadRepositories()
        }

        private fun beginOperation(operation: WorkbenchOperation): Boolean {
            if (activeOperation != null) return false
            activeOperation = operation
            return true
        }

        private fun endOperation(operation: WorkbenchOperation) {
            if (activeOperation == operation) activeOperation = null
        }

        fun loadRepositories() {
            if (!beginOperation(WorkbenchOperation.LoadingRepositories)) return
            _uiState.update { it.copy(repoPicker = GitHubRepoPickerUiState.Loading) }
            viewModelScope.launch {
                try {
                    when (val result = getGitHubConnection()) {
                        is GitHubConnectionResult.Success ->
                            _uiState.update { state ->
                                when (val connection = result.value) {
                                    GitHubConnectionState.Disconnected ->
                                        state.copy(
                                            repoPicker = GitHubRepoPickerUiState.Disconnected(),
                                            selectedRepository = null,
                                        )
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
                            _uiState.update {
                                it.copy(
                                    repoPicker = GitHubRepoPickerUiState.Failed(),
                                    selectedRepository = null,
                                )
                            }
                    }
                } finally {
                    endOperation(WorkbenchOperation.LoadingRepositories)
                }
            }
        }

        /** Picker Connect action (ENC-814): mint a connect URL and hand it to the caller's browser opener. */
        fun onConnectGitHub(openUrl: (String) -> Unit) {
            viewModelScope.launch {
                val result = getGitHubConnectUrl()
                if (result is GitHubConnectionResult.Success &&
                    isValidGitHubConnectUrl(result.value)
                ) {
                    openUrl(result.value)
                }
            }
        }

        fun onRepositorySelected(repository: String) {
            _uiState.update { it.copy(selectedRepository = repository) }
        }

        fun onSetupWithAgent() {
            val repository = _uiState.value.selectedRepository ?: return
            viewModelScope.launch { _events.send(WorkbenchEvent.NavigateToChat(repository)) }
        }

        fun onManualConfigure() {
            if (_uiState.value.selectedRepository == null) return
            _uiState.update { it.copy(step = WorkbenchStepUi.ManualForm(CacEnvironmentSetupFormUiState())) }
        }

        fun onBackToSetup() {
            _uiState.update { it.copy(step = WorkbenchStepUi.Setup) }
        }

        fun onNameChange(name: String) = updateForm { it.copy(name = name) }

        fun onSetupScriptChange(script: String) = updateForm { it.copy(setupScript = script) }

        fun onComputeOptionSelected(option: CacComputeOptionUi) = updateForm { it.copy(computeOption = option) }

        fun onCustomVcpuChange(value: String) = updateForm { it.copy(customVcpu = value.filter(Char::isDigit)) }

        fun onCustomRamGbChange(value: String) = updateForm { it.copy(customRamGb = value.filter(Char::isDigit)) }

        fun onSave() {
            val step = _uiState.value.step as? WorkbenchStepUi.ManualForm ?: return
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
            _uiState.update { state ->
                val current = state.step as? WorkbenchStepUi.ManualForm ?: return@update state
                state.copy(
                    step =
                        current.copy(
                            form = current.form.copy(isSaving = true, errors = emptyList(), saveErrorMessage = null),
                            message = null,
                        ),
                )
            }
            viewModelScope.launch {
                try {
                    val draft =
                        CacEnvironmentDraft(
                            name = form.name,
                            repoSlug = _uiState.value.selectedRepository.orEmpty(),
                            computeSpec = computeSpec,
                            setupScript = form.setupScript,
                        )
                    when (val result = saveEnvironmentDraft(draft)) {
                        is CacEnvironmentResult.Success -> {
                            pendingRevisionToken = result.value.revisionToken
                            _uiState.update {
                                it.copy(
                                    step =
                                        WorkbenchStepUi.Review(
                                            review = result.value.toReviewUiState(),
                                            computeOption = result.value.computeSpec.toUiOption(),
                                        ),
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
                            _uiState.update { state ->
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
                } finally {
                    endOperation(WorkbenchOperation.Saving)
                }
            }
        }

        /** Deep-link entry: load the review surface for [environmentName]. */
        fun openReview(environmentName: String) {
            reviewJob?.cancel()
            reviewJob =
                viewModelScope.launch {
                    loadReview(environmentName, message = null)
                }
        }

        private suspend fun loadReview(
            environmentName: String,
            message: WorkbenchMessageUi?,
        ) {
            when (val result = getEnvironmentForApproval(environmentName)) {
                is CacEnvironmentResult.Success -> {
                    pendingRevisionToken = result.value.revisionToken
                    _uiState.update {
                        it.copy(
                            step =
                                WorkbenchStepUi.Review(
                                    review = result.value.toReviewUiState(),
                                    computeOption = result.value.computeSpec.toUiOption(),
                                    message = message,
                                ),
                        )
                    }
                }
                CacEnvironmentResult.NotFound ->
                    _uiState.update {
                        it.copy(
                            step =
                                WorkbenchStepUi.Review(
                                    review = null,
                                    message = message ?: WorkbenchMessageUi.ReviewNotFound,
                                ),
                        )
                    }
                else ->
                    _uiState.update {
                        it.copy(
                            step =
                                WorkbenchStepUi.Review(
                                    review = null,
                                    message = message ?: WorkbenchMessageUi.ReviewLoadFailed,
                                ),
                        )
                    }
            }
        }

        fun onApprove() {
            val step = _uiState.value.step as? WorkbenchStepUi.Review ?: return
            val review = step.review ?: return
            val token = pendingRevisionToken ?: return
            if (!beginOperation(WorkbenchOperation.Approving)) return
            _uiState.update {
                it.copy(
                    step = step.copy(review = review.copy(isApproving = true), message = null),
                )
            }
            viewModelScope.launch {
                try {
                    when (val result = approveEnvironment(review.name, token)) {
                        is CacEnvironmentResult.Success -> {
                            pendingRevisionToken = result.value.revisionToken
                            _uiState.update {
                                it.copy(
                                    step =
                                        WorkbenchStepUi.Review(
                                            review = result.value.toReviewUiState(),
                                            computeOption = result.value.computeSpec.toUiOption(),
                                        ),
                                )
                            }
                        }
                        CacEnvironmentResult.RevisionMismatch -> {
                            // Reload the current revision, then re-apply the
                            // warning so it survives the reload.
                            loadReview(review.name, message = WorkbenchMessageUi.RevisionChanged)
                        }
                        else ->
                            _uiState.update {
                                it.copy(
                                    step =
                                        step.copy(
                                            review = review.copy(isApproving = false),
                                            message = WorkbenchMessageUi.ApproveFailed,
                                        ),
                                )
                            }
                    }
                } finally {
                    endOperation(WorkbenchOperation.Approving)
                }
            }
        }

        private fun updateForm(transform: (CacEnvironmentSetupFormUiState) -> CacEnvironmentSetupFormUiState) {
            _uiState.update { state ->
                val step = state.step as? WorkbenchStepUi.ManualForm ?: return@update state
                state.copy(step = step.copy(form = transform(step.form)))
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

internal fun CacComputeSpec.toUiOption(): CacComputeOptionUi =
    when (this) {
        CacComputeSpec.Small -> CacComputeOptionUi.Small
        CacComputeSpec.Medium -> CacComputeOptionUi.Medium
        CacComputeSpec.Large -> CacComputeOptionUi.Large
        is CacComputeSpec.Custom -> CacComputeOptionUi.Custom
    }

internal fun CacEnvironmentValidationError.toUi(): CacEnvironmentFormErrorUi =
    when (this) {
        CacEnvironmentValidationError.BLANK_NAME -> CacEnvironmentFormErrorUi.BlankName
        CacEnvironmentValidationError.INVALID_REPO_SLUG -> CacEnvironmentFormErrorUi.InvalidRepository
        CacEnvironmentValidationError.BLANK_SETUP_SCRIPT -> CacEnvironmentFormErrorUi.BlankSetupScript
    }

/**
 * Maps a domain summary to the review presentation state. The compute label
 * carries the option key ("Small"/"Medium"/"Large"/"Custom"); the screen
 * resolves it to a string resource. The detail carries raw vCPU/RAM numbers.
 */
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
