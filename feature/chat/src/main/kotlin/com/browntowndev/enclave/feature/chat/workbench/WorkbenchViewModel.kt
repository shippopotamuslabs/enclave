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
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentValidationError
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.toEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.toReviewStatusUi
import com.browntowndev.enclave.feature.chat.toUi
import dagger.hilt.android.lifecycle.HiltViewModel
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

internal const val WORKBENCH_POLL_INTERVAL_MS = 2_000L
internal const val WORKBENCH_POLL_MAX_CONSECUTIVE_FAILURES = 5
internal const val WORKBENCH_SAVE_OPERATION = "chat.workbench.save"
internal const val WORKBENCH_APPROVE_OPERATION = "chat.workbench.approve"
internal const val WORKBENCH_PUBLISH_OPERATION = "chat.workbench.publish"
internal const val WORKBENCH_REVIEW_LOAD_OPERATION = "chat.workbench.review.load"
internal const val WORKBENCH_ENVIRONMENTS_LOAD_OPERATION = "chat.workbench.environments.load"
internal const val WORKBENCH_POLL_OPERATION = "chat.workbench.poll"

/** User-facing workbench messages (ENC-814): the route resolves these to string resources. */
enum class WorkbenchMessageUi {
    SaveFailed,
    ReviewLoadFailed,
    ReviewNotFound,
    ApproveFailed,
    PublishFailed,
    RevisionChanged,
}

/**
 * Review content in presentation terms only (ENC-814): compute stays an
 * enum plus raw vCPU/RAM numbers; the screen formats labels and detail
 * copy from string resources.
 */
@Immutable
data class WorkbenchReviewUi(
    val name: String,
    val repoSlug: String,
    val computeOption: CacComputeOptionUi?,
    val vcpu: Int?,
    val ramGb: Int?,
    val setupScript: String,
    val scriptHash: String,
    val status: CacEnvironmentReviewStatusUi,
    val isApproving: Boolean = false,
    val scriptRevision: Int? = null,
    val version: Int? = null,
    val checkpointRef: String? = null,
    val publishError: String? = null,
    val isPublishing: Boolean = false,
    val isSubmittingDraft: Boolean = false,
)

/** Setup environment list state (ENC-1132), mirroring [GitHubRepoPickerUiState]. */
@Immutable
sealed interface WorkbenchEnvironmentListUiState {
    data object Loading : WorkbenchEnvironmentListUiState

    data class Ready(
        val rows: List<WorkbenchEnvironmentRowUi>,
    ) : WorkbenchEnvironmentListUiState

    data class Failed(
        val message: String = "",
    ) : WorkbenchEnvironmentListUiState
}

/** The workbench step; each step owns exactly the state it renders (ENC-814). */
sealed interface WorkbenchStepUi {
    data class Setup(
        val repoPicker: GitHubRepoPickerUiState = GitHubRepoPickerUiState.Loading,
        val selectedRepository: String? = null,
        val environments: WorkbenchEnvironmentListUiState = WorkbenchEnvironmentListUiState.Loading,
    ) : WorkbenchStepUi

    data class ManualForm(
        val selectedRepository: String,
        val form: CacEnvironmentSetupFormUiState = CacEnvironmentSetupFormUiState(),
        val message: WorkbenchMessageUi? = null,
    ) : WorkbenchStepUi

    data class Review(
        val review: WorkbenchReviewUi,
        val message: WorkbenchMessageUi? = null,
    ) : WorkbenchStepUi

    data class ReviewFailed(
        val message: WorkbenchMessageUi,
    ) : WorkbenchStepUi
}

/** Presentation state for the workbench screen (ENC-814): a single step. */
@Immutable
data class WorkbenchUiState(
    val step: WorkbenchStepUi = WorkbenchStepUi.Setup(),
    val access: CacAccessUi = CacAccessUi.Hidden,
    val signedOut: Boolean = false,
)

/** One-shot workbench events (ENC-814). */
sealed interface WorkbenchEvent {
    /** The user picked "Set up with agent": hand off to chat for [repoSlug]. */
    data class NavigateToChat(val repoSlug: String) : WorkbenchEvent
}

internal enum class WorkbenchOperation {
    LoadingRepositories,
    Saving,
    LoadingReview,
    Approving,
    Publishing,
    SubmittingDraft,
}

/**
 * Workbench state holder (ENC-814): repository list from the GitHub
 * connection use case, manual save and approval through the Slice 1
 * environment management use cases. Domain models are mapped to
 * presentation types here; the reviewed revision token never reaches
 * the UI state. One [activeOperation] guard serializes every async
 * operation, including review loads (a new load cancels the old job).
 */
@HiltViewModel
class WorkbenchViewModel
    @Inject
    constructor(
        internal val getGitHubConnection: GetGitHubConnectionUseCase,
        private val getGitHubConnectUrl: GetGitHubConnectUrlUseCase,
        private val saveEnvironmentDraft: SaveCacEnvironmentDraftUseCase,
        internal val getEnvironmentForApproval: GetCacEnvironmentForApprovalUseCase,
        private val approveEnvironment: ApproveCacEnvironmentUseCase,
        private val publishEnvironment: PublishCacEnvironmentUseCase,
        internal val listEnvironments: ListCacEnvironmentSummariesUseCase,
        private val observeEntitlementState: ObserveEntitlementStateUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(WorkbenchUiState())
        val uiState: StateFlow<WorkbenchUiState> =
            combine(_uiState, observeEntitlementState()) { state, entitlement ->
                state.copy(
                    access = entitlement.toCacAccess().toUi(),
                    signedOut = entitlement == EntitlementState.SignedOut,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = WorkbenchUiState(),
            )

        private val _events = Channel<WorkbenchEvent>(Channel.BUFFERED)
        val events: Flow<WorkbenchEvent> = _events.receiveAsFlow()

        internal var pendingRevisionToken: String? = null
        internal var activeOperation: WorkbenchOperation? = null
        private var reviewJob: Job? = null
        private var environmentListJob: Job? = null
        private var pollingJob: Job? = null
        internal var pollConsecutiveFailures: Int = 0

        private fun beginOperation(operation: WorkbenchOperation): Boolean {
            if (activeOperation != null) return false
            activeOperation = operation
            return true
        }

        private fun endOperation(operation: WorkbenchOperation) {
            if (activeOperation == operation) activeOperation = null
        }

        internal fun mutableUiStateFlow(): MutableStateFlow<WorkbenchUiState> = _uiState


        private fun isLive(): Boolean = observeEntitlementState().value.toCacAccess() == CacAccess.Live

        fun loadRepositories() {
            if (!isLive()) return
            loadEnvironmentList()
            if (!beginOperation(WorkbenchOperation.LoadingRepositories)) return
            showRepoPickerLoading()
            viewModelScope.launch {
                try {
                    applyConnectionResult(getGitHubConnection())
                } finally {
                    endOperation(WorkbenchOperation.LoadingRepositories)
                }
            }
        }






        /**
         * Setup environment list load (ENC-1132): runs in its own job alongside
         * the repository load so a failure in either list never clobbers the other.
         */
        private fun loadEnvironmentList() {
            environmentListJob?.cancel()
            _uiState.update { state ->
                val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
                state.copy(step = setup.copy(environments = WorkbenchEnvironmentListUiState.Loading))
            }
            environmentListJob =
                viewModelScope.launch {
                    when (val result = listEnvironments()) {
                        is CacEnvironmentResult.Success -> {
                            val rows = result.value.map { it.toEnvironmentRowUi() }
                            _uiState.update { state ->
                                val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
                                state.copy(
                                    step = setup.copy(environments = WorkbenchEnvironmentListUiState.Ready(rows)),
                                )
                            }
                            maybeStartPolling()
                        }
                        else -> {
                            (result as? CacEnvironmentResult.RemoteFailure)?.let { failure ->
                                reportRemoteFailure(
                                    WORKBENCH_ENVIRONMENTS_LOAD_OPERATION,
                                    "Workbench environment list load failed",
                                    failure.error,
                                )
                            }
                            _uiState.update { state ->
                                val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
                                state.copy(
                                    step = setup.copy(environments = WorkbenchEnvironmentListUiState.Failed()),
                                )
                            }
                        }
                    }
                }
        }

        /** Picker Connect action (ENC-814): mint a connect URL and hand it to the caller's browser opener. */
        fun onConnectGitHub(openUrl: (String) -> Unit) {
            viewModelScope.launch {
                val result = getGitHubConnectUrl()
                if (result is GitHubConnectionResult.Success && isValidGitHubConnectUrl(result.value)) {
                    openUrl(result.value)
                }
            }
        }

        fun onRepositorySelected(repository: String) {
            _uiState.update { state ->
                val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
                state.copy(step = setup.copy(selectedRepository = repository))
            }
        }

        fun onSetupWithAgent() {
            val repository = setupStep().selectedRepository ?: return
            viewModelScope.launch { _events.send(WorkbenchEvent.NavigateToChat(repository)) }
        }

        fun onManualConfigure() {
            val repository = setupStep().selectedRepository ?: return
            _uiState.update { it.copy(step = WorkbenchStepUi.ManualForm(selectedRepository = repository)) }
        }

        fun onBackToSetup() {
            stopPolling()
            _uiState.update { state ->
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
            _uiState.update {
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
                    scope = viewModelScope,
                    step = step,
                    form = form,
                    computeSpec = computeSpec,
                    saveDraft = saveEnvironmentDraft,
                    applyReview = { summary -> applyReview(summary) },
                    updateForm = ::updateForm,
                    reportFailure = { operation, label, error -> reportRemoteFailure(operation, label, error) },
                    uiState = _uiState,
                    endOperation = ::endOperation,
                ),
            )
        }

        /** Deep-link entry: load the review surface for [environmentName]. */
        fun openReview(environmentName: String) {
            if (!isLive()) return
            // Review loads share the single operation guard; a new load
            // cancels the in-flight one instead of racing it.
            if (activeOperation != null && activeOperation != WorkbenchOperation.LoadingReview) return
            reviewJob?.cancel()
            activeOperation = WorkbenchOperation.LoadingReview
            reviewJob =
                viewModelScope.launch {
                    try {
                        loadReview(environmentName, message = null)
                    } finally {
                        endOperation(WorkbenchOperation.LoadingReview)
                    }
                }
        }

        private suspend fun loadReview(
            environmentName: String,
            message: WorkbenchMessageUi?,
        ) {
            stopPolling()
            when (val result = getEnvironmentForApproval(environmentName)) {
                is CacEnvironmentResult.Success -> applyReview(result.value, message = message)
                CacEnvironmentResult.NotFound ->
                    _uiState.update {
                        it.copy(
                            step =
                                WorkbenchStepUi.ReviewFailed(
                                    message = message ?: WorkbenchMessageUi.ReviewNotFound,
                                ),
                        )
                    }
                is CacEnvironmentResult.RemoteFailure -> {
                    reportRemoteFailure(
                        WORKBENCH_REVIEW_LOAD_OPERATION,
                        "Workbench review load failed",
                        result.error,
                    )
                    _uiState.update {
                        it.copy(
                            step =
                                WorkbenchStepUi.ReviewFailed(
                                    message = message ?: WorkbenchMessageUi.ReviewLoadFailed,
                                ),
                        )
                    }
                }
                else ->
                    _uiState.update {
                        it.copy(
                            step =
                                WorkbenchStepUi.ReviewFailed(
                                    message = message ?: WorkbenchMessageUi.ReviewLoadFailed,
                                ),
                        )
                    }
            }
        }

        fun onApprove() {
            val step = _uiState.value.step as? WorkbenchStepUi.Review ?: return
            val review = step.review
            val token = pendingRevisionToken ?: return
            if (!beginOperation(WorkbenchOperation.Approving)) return
            _uiState.update {
                it.copy(step = step.copy(review = review.copy(isApproving = true), message = null))
            }
            viewModelScope.launch {
                try {
                    when (val result = approveEnvironment(review.name, token)) {
                        is CacEnvironmentResult.Success -> applyReview(result.value, fallback = review)
                        CacEnvironmentResult.RevisionMismatch -> {
                            // Reload the current revision, then re-apply the
                            // warning so it survives the reload.
                            endOperation(WorkbenchOperation.Approving)
                            loadReview(review.name, message = WorkbenchMessageUi.RevisionChanged)
                        }
                        is CacEnvironmentResult.RemoteFailure -> {
                            reportRemoteFailure(
                                WORKBENCH_APPROVE_OPERATION,
                                "Workbench approve failed",
                                result.error,
                            )
                            _uiState.update { state ->
                                val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                                state.copy(
                                    step =
                                        current.copy(
                                            review = current.review.copy(isApproving = false),
                                            message = WorkbenchMessageUi.ApproveFailed,
                                        ),
                                )
                            }
                        }
                        else ->
                            _uiState.update { state ->
                                val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                                state.copy(
                                    step =
                                        current.copy(
                                            review = current.review.copy(isApproving = false),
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

        fun onPublish() {
            val step = _uiState.value.step as? WorkbenchStepUi.Review ?: return
            val review = step.review
            val token = pendingRevisionToken ?: return
            if (review.status != CacEnvironmentReviewStatusUi.Approved) return
            if (!beginOperation(WorkbenchOperation.Publishing)) return
            _uiState.update {
                it.copy(step = step.copy(review = review.copy(isPublishing = true), message = null))
            }
            viewModelScope.launch {
                try {
                    when (val result = publishEnvironment(review.name, token)) {
                        is CacEnvironmentResult.Success -> applyReview(result.value, fallback = review)
                        CacEnvironmentResult.RevisionMismatch -> {
                            endOperation(WorkbenchOperation.Publishing)
                            loadReview(review.name, message = WorkbenchMessageUi.RevisionChanged)
                        }
                        is CacEnvironmentResult.RemoteFailure -> {
                            reportRemoteFailure(
                                WORKBENCH_PUBLISH_OPERATION,
                                "Workbench publish failed",
                                result.error,
                            )
                            _uiState.update { state ->
                                val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                                state.copy(
                                    step =
                                        current.copy(
                                            review = current.review.copy(isPublishing = false),
                                            message = WorkbenchMessageUi.PublishFailed,
                                        ),
                                )
                            }
                        }
                        else ->
                            _uiState.update { state ->
                                val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                                state.copy(
                                    step =
                                        current.copy(
                                            review = current.review.copy(isPublishing = false),
                                            message = WorkbenchMessageUi.PublishFailed,
                                        ),
                                )
                            }
                    }
                } finally {
                    endOperation(WorkbenchOperation.Publishing)
                }
            }
        }

        fun onSubmitLocalDraft() {
            val step = _uiState.value.step as? WorkbenchStepUi.Review ?: return
            val review = step.review
            if (pendingRevisionToken != null) return
            if (review.status != CacEnvironmentReviewStatusUi.Draft) return
            val computeSpec =
                review.toComputeSpecOrNull() ?: run {
                    _uiState.update { state ->
                        val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                        state.copy(step = current.copy(message = WorkbenchMessageUi.SaveFailed))
                    }
                    return
                }
            if (!beginOperation(WorkbenchOperation.SubmittingDraft)) return
            _uiState.update {
                it.copy(step = step.copy(review = review.copy(isSubmittingDraft = true), message = null))
            }
            viewModelScope.launch {
                try {
                    val draft =
                        CacEnvironmentDraft(
                            name = review.name,
                            repoSlug = review.repoSlug,
                            computeSpec = computeSpec,
                            setupScript = review.setupScript,
                        )
                    when (val result = saveEnvironmentDraft(draft)) {
                        is CacEnvironmentResult.Success -> applyReview(result.value)
                        is CacEnvironmentResult.RemoteFailure -> {
                            reportRemoteFailure(WORKBENCH_SAVE_OPERATION, "Workbench save failed", result.error)
                            _uiState.update { state ->
                                val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                                state.copy(
                                    step =
                                        current.copy(
                                            review = current.review.copy(isSubmittingDraft = false),
                                            message = WorkbenchMessageUi.SaveFailed,
                                        ),
                                )
                            }
                        }
                        else ->
                            _uiState.update { state ->
                                val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                                state.copy(
                                    step =
                                        current.copy(
                                            review = current.review.copy(isSubmittingDraft = false),
                                            message = WorkbenchMessageUi.SaveFailed,
                                        ),
                                )
                            }
                    }
                } finally {
                    endOperation(WorkbenchOperation.SubmittingDraft)
                }
            }
        }

        private fun applyReview(
            summary: CacEnvironmentApprovalSummary,
            message: WorkbenchMessageUi? = null,
            fallback: WorkbenchReviewUi? = null,
        ) {
            val preserved = if (fallback != null) summary.preservingBlankFields(fallback) else summary
            pendingRevisionToken =
                (preserved as? CacEnvironmentApprovalSummary.Daemon)?.revisionToken?.takeIf { it.isNotBlank() }
            _uiState.update {
                it.copy(step = WorkbenchStepUi.Review(review = preserved.toReviewUi(), message = message))
            }
            stopPolling()
            maybeStartPolling()
        }

        private fun maybeStartPolling() {
            if (pollingJob?.isActive == true) return
            val publishing =
                when (val step = _uiState.value.step) {
                    is WorkbenchStepUi.Setup ->
                        (step.environments as? WorkbenchEnvironmentListUiState.Ready)
                            ?.rows
                            ?.any { it.status == CacEnvironmentReviewStatusUi.Publishing } == true
                    is WorkbenchStepUi.Review -> step.review.status == CacEnvironmentReviewStatusUi.Publishing
                    else -> false
                }
            if (!publishing) return
            pollConsecutiveFailures = 0
            pollingJob =
                viewModelScope.launch {
                    while (isActive) {
                        delay(WORKBENCH_POLL_INTERVAL_MS)
                        if (!pollOnce()) break
                    }
                }
        }

        private fun stopPolling() {
            pollingJob?.cancel()
            pollingJob = null
            pollConsecutiveFailures = 0
        }

        /** Records one failed poll tick; reports only the first failure of a streak. Returns true when the cap stops polling. */
        internal fun recordPollFailure(error: CacRemoteException): Boolean {
            if (pollConsecutiveFailures == 0) {
                reportRemoteFailure(WORKBENCH_POLL_OPERATION, "Workbench poll failed", error)
            }
            pollConsecutiveFailures++
            return pollConsecutiveFailures >= WORKBENCH_POLL_MAX_CONSECUTIVE_FAILURES
        }

        private suspend fun pollOnce(): Boolean {
            val step = _uiState.value.step
            if (step is WorkbenchStepUi.Review) return pollReviewStep(step)
            if (step is WorkbenchStepUi.Setup) return pollSetupStep()
            return false
        }







        private fun reportRemoteFailure(
            operationName: String,
            label: String,
            error: CacRemoteException,
        ) {
            errorHandler.reportCacFailure(
                operationName,
                label,
                error.toConnectionDiagnostic(),
                OperationErrorType.fromHttpStatus(null),
            )
        }

        private fun updateForm(transform: (CacEnvironmentSetupFormUiState) -> CacEnvironmentSetupFormUiState) {
            _uiState.update { state ->
                val step = state.step as? WorkbenchStepUi.ManualForm ?: return@update state
                state.copy(step = step.copy(form = transform(step.form)))
            }
        }
    }

private data class LaunchSaveWorkbenchArgs(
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

private fun launchSaveWorkbench(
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

private fun WorkbenchViewModel.setupStep(): WorkbenchStepUi.Setup =
    mutableUiStateFlow().value.step as? WorkbenchStepUi.Setup ?: WorkbenchStepUi.Setup()

private fun WorkbenchViewModel.showRepoPickerLoading() {
    mutableUiStateFlow().update { state ->
        val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
        state.copy(step = setup.copy(repoPicker = GitHubRepoPickerUiState.Loading))
    }
}

private fun WorkbenchViewModel.applyConnectionResult(result: GitHubConnectionResult<GitHubConnectionState>) {
    when (result) {
        is GitHubConnectionResult.Success -> applyConnectionState(result.value)
        is GitHubConnectionResult.Failure -> applyConnectionFailure()
    }
}

private fun WorkbenchViewModel.applyConnectionState(connection: GitHubConnectionState) {
    mutableUiStateFlow().update { state ->
        val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
        state.copy(step = setupStepForConnection(setup, connection))
    }
}

private fun WorkbenchViewModel.setupStepForConnection(
    setup: WorkbenchStepUi.Setup,
    connection: GitHubConnectionState,
): WorkbenchStepUi.Setup =
    when (connection) {
        GitHubConnectionState.Disconnected ->
            setup.copy(
                repoPicker = GitHubRepoPickerUiState.Disconnected(),
                selectedRepository = null,
            )
        is GitHubConnectionState.Connected ->
            setup.copy(
                repoPicker =
                    if (connection.repositories.isEmpty()) {
                        GitHubRepoPickerUiState.Empty
                    } else {
                        GitHubRepoPickerUiState.Ready(connection.repositories)
                    },
                selectedRepository =
                    setup.selectedRepository?.takeIf { it in connection.repositories },
            )
    }

private fun WorkbenchViewModel.applyConnectionFailure() {
    mutableUiStateFlow().update { state ->
        val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
        state.copy(
            step =
                setup.copy(
                    repoPicker = GitHubRepoPickerUiState.Failed(),
                    selectedRepository = null,
                ),
        )
    }
}

private suspend fun WorkbenchViewModel.pollReviewStep(step: WorkbenchStepUi.Review): Boolean {
    val currentReview = step.review
    val reviewName = currentReview.name
    if (activeOperation != null) {
        return currentReview.status == CacEnvironmentReviewStatusUi.Publishing
    }
    return when (val result = getEnvironmentForApproval(reviewName)) {
        is CacEnvironmentResult.Success -> applyReviewPollSuccess(result.value, reviewName)
        CacEnvironmentResult.NotFound -> applyReviewPollNotFound(reviewName)
        CacEnvironmentResult.InvalidInput -> {
            pollConsecutiveFailures = 0
            false
        }
        is CacEnvironmentResult.RemoteFailure -> !recordPollFailure(result.error)
        else -> {
            pollConsecutiveFailures = 0
            false
        }
    }
}

private fun WorkbenchViewModel.applyReviewPollSuccess(
    summary: CacEnvironmentApprovalSummary,
    reviewName: String,
): Boolean {
    pollConsecutiveFailures = 0
    val discardedStatus = summary.toReviewUi().status
    val latestStep = mutableUiStateFlow().value.step as? WorkbenchStepUi.Review
    if (isReviewPollStale(latestStep, reviewName)) {
        // Snapshot raced a new operation or navigation: discard it
        // and continue from its status without applying it.
        return discardedStatus == CacEnvironmentReviewStatusUi.Publishing
    }
    val latestReview = latestStep?.review
        ?: return discardedStatus == CacEnvironmentReviewStatusUi.Publishing
    val preserved = summary.preservingBlankFields(latestReview)
    pendingRevisionToken =
        (preserved as? CacEnvironmentApprovalSummary.Daemon)?.revisionToken?.takeIf { it.isNotBlank() }
    val refreshed = preserved.toReviewUi()
    mutableUiStateFlow().update { state ->
        val current = state.step as? WorkbenchStepUi.Review ?: return@update state
        if (current.review.name != reviewName) return@update state
        state.copy(step = current.copy(review = refreshed))
    }
    return refreshed.status == CacEnvironmentReviewStatusUi.Publishing
}

private fun WorkbenchViewModel.isReviewPollStale(
    latestStep: WorkbenchStepUi.Review?,
    reviewName: String,
): Boolean = activeOperation != null || latestStep?.review?.name != reviewName
private fun WorkbenchViewModel.applyReviewPollNotFound(reviewName: String): Boolean {
    pollConsecutiveFailures = 0
    val stillSameReview =
        (mutableUiStateFlow().value.step as? WorkbenchStepUi.Review)?.review?.name == reviewName
    if (stillSameReview) {
        mutableUiStateFlow().update {
            it.copy(step = WorkbenchStepUi.ReviewFailed(message = WorkbenchMessageUi.ReviewNotFound))
        }
    }
    return false
}

private suspend fun WorkbenchViewModel.pollSetupStep(): Boolean =
    when (val result = listEnvironments()) {
        is CacEnvironmentResult.Success -> applySetupPollSuccess(result.value)
        is CacEnvironmentResult.RemoteFailure ->
            !recordPollFailure(result.error) && mutableUiStateFlow().value.step is WorkbenchStepUi.Setup
        else -> {
            pollConsecutiveFailures = 0
            false
        }
    }

private fun WorkbenchViewModel.applySetupPollSuccess(
    summaries: List<com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary>,
): Boolean {
    pollConsecutiveFailures = 0
    val rows = summaries.map { it.toEnvironmentRowUi() }
    val publishing = rows.any { it.status == CacEnvironmentReviewStatusUi.Publishing }
    mutableUiStateFlow().update { state ->
        val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
        state.copy(step = setup.copy(environments = WorkbenchEnvironmentListUiState.Ready(rows)))
    }
    return publishing && mutableUiStateFlow().value.step is WorkbenchStepUi.Setup
}
