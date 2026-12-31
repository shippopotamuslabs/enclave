package com.browntowndev.enclave.feature.chat.workbench

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.decisionTrace
import com.browntowndev.enclave.application.telemetry.emitDecisionTraceSafely
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.ui.cac.CacComputeOptionUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.toTraceKind
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.toUi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

internal const val WORKBENCH_POLL_INTERVAL_MS = 2_000L
internal const val WORKBENCH_POLL_MAX_CONSECUTIVE_FAILURES = 5
internal const val WORKBENCH_SAVE_OPERATION = "chat.workbench.save"
internal const val WORKBENCH_APPROVE_OPERATION = "chat.workbench.approve"
internal const val WORKBENCH_PUBLISH_OPERATION = "chat.workbench.publish"
internal const val WORKBENCH_REVIEW_LOAD_OPERATION = "chat.workbench.review.load"
internal const val WORKBENCH_ENVIRONMENTS_LOAD_OPERATION = "chat.workbench.environments.load"
internal const val WORKBENCH_POLL_OPERATION = "chat.workbench.poll"
internal const val WORKBENCH_GITHUB_CONNECT_OPERATION = "chat.workbench.github.connect"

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
 * Workbench state holder (ENC-814, ENC-1377): owns the shared workbench
 * state and the coordinators that split the work by responsibility —
 * [WorkbenchConnectionCoordinator] (repository picker and GitHub
 * connect), [WorkbenchSetupCoordinator] (setup selection and the
 * environment list), [WorkbenchFormCoordinator] (manual form edits and
 * save), [WorkbenchReviewCoordinator] (review load and
 * approve/publish), and [WorkbenchPollingCoordinator] (publishing-state
 * polling). The route and tests drive those coordinators directly;
 * domain models are mapped to presentation types in the coordinators
 * and in the mappers in this package. The reviewed revision token never
 * reaches the UI state. One operation guard in [WorkbenchSharedState]
 * serializes every async operation, including review loads (a new load
 * cancels the old job).
 */
@HiltViewModel
class WorkbenchViewModel
    @Inject
    constructor(
        private val connectionDeps: WorkbenchConnectionDeps,
        private val environmentDeps: WorkbenchEnvironmentDeps,
        internal val observeEntitlementState: ObserveEntitlementStateUseCase,
        internal val errorHandler: ViewModelErrorHandler,
        private val telemetry: Telemetry = NoopTelemetry,
    ) : ViewModel() {
        init {
            // ENC-1354: one SURFACE_OBSERVED trace per distinct entitlement
            // observation feeding the sheet access state.
            observeEntitlementState()
                .onEach { entitlement ->
                    telemetry.emitDecisionTraceSafely(
                        decisionTrace(
                            point = DecisionTracePoint.SURFACE_OBSERVED,
                            surface = DecisionSurface.WORKBENCH_SHEET,
                            entitlementStateKind = entitlement.toTraceKind(),
                            cacAccess = entitlement.toCacAccess(),
                        ),
                    )
                }.launchIn(viewModelScope)
        }

        internal val sharedState = WorkbenchSharedState(observeEntitlementState, errorHandler)

        internal val pollingCoordinator =
            WorkbenchPollingCoordinator(environmentDeps, sharedState, viewModelScope)

        internal val connectionCoordinator: WorkbenchConnectionCoordinator =
            WorkbenchConnectionCoordinator(
                connectionDeps = connectionDeps,
                sharedState = sharedState,
                errorHandler = errorHandler,
                scope = viewModelScope,
                loadEnvironmentList = { setupCoordinator.loadEnvironmentList() },
            )

        internal val setupCoordinator: WorkbenchSetupCoordinator =
            WorkbenchSetupCoordinator(
                listEnvironments = environmentDeps.listEnvironments,
                sharedState = sharedState,
                pollingCoordinator = pollingCoordinator,
                scope = viewModelScope,
                loadRepositories = { connectionCoordinator.loadRepositories() },
            )

        internal val reviewCoordinator =
            WorkbenchReviewCoordinator(
                environmentDeps = environmentDeps,
                saveEnvironmentDraft = connectionDeps.saveEnvironmentDraft,
                sharedState = sharedState,
                pollingCoordinator = pollingCoordinator,
                scope = viewModelScope,
            )

        internal val formCoordinator =
            WorkbenchFormCoordinator(
                saveEnvironmentDraft = connectionDeps.saveEnvironmentDraft,
                sharedState = sharedState,
                scope = viewModelScope,
                applyReview = { summary -> reviewCoordinator.applyReview(summary) },
            )

        val uiState: StateFlow<WorkbenchUiState> =
            combine(sharedState._uiState, observeEntitlementState()) { state, entitlement ->
                state.copy(
                    access = entitlement.toCacAccess().toUi(),
                    signedOut = entitlement == EntitlementState.SignedOut,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = WorkbenchUiState(),
            )

        val events: Flow<WorkbenchEvent> = sharedState._events.receiveAsFlow()
    }
