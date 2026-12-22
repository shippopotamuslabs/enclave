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
 * Review-load and polling events split out of [WorkbenchViewModel] so the class stays under the TooManyFunctions threshold (ENC-943).
 */

internal fun WorkbenchViewModel.isLive(): Boolean = observeEntitlementState().value.toCacAccess() == CacAccess.Live

/**
 * Setup environment list load (ENC-1132): runs in its own job alongside
 * the repository load so a failure in either list never clobbers the other.
 */
internal fun WorkbenchViewModel.loadEnvironmentList() {
    environmentListJob?.cancel()
    mutableUiStateFlow().update { state ->
        val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
        state.copy(step = setup.copy(environments = WorkbenchEnvironmentListUiState.Loading))
    }
    environmentListJob =
        vmScope.launch {
            when (val result = listEnvironments()) {
                is CacEnvironmentResult.Success -> {
                    val rows = result.value.map { it.toEnvironmentRowUi() }
                    mutableUiStateFlow().update { state ->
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
                    mutableUiStateFlow().update { state ->
                        val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
                        state.copy(
                            step = setup.copy(environments = WorkbenchEnvironmentListUiState.Failed()),
                        )
                    }
                }
            }
        }
}

/** Deep-link entry: load the review surface for [environmentName]. */
fun WorkbenchViewModel.openReview(environmentName: String) {
    if (!isLive()) return
    // Review loads share the single operation guard; a new load
    // cancels the in-flight one instead of racing it.
    if (activeOperation != null && activeOperation != WorkbenchOperation.LoadingReview) return
    reviewJob?.cancel()
    activeOperation = WorkbenchOperation.LoadingReview
    reviewJob =
        vmScope.launch {
            try {
                loadReview(environmentName, message = null)
            } finally {
                endOperation(WorkbenchOperation.LoadingReview)
            }
        }
}

internal suspend fun WorkbenchViewModel.loadReview(
    environmentName: String,
    message: WorkbenchMessageUi?,
) {
    stopPolling()
    when (val result = getEnvironmentForApproval(environmentName)) {
        is CacEnvironmentResult.Success -> applyReview(result.value, message = message)
        CacEnvironmentResult.NotFound ->
            mutableUiStateFlow().update {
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
            mutableUiStateFlow().update {
                it.copy(
                    step =
                        WorkbenchStepUi.ReviewFailed(
                            message = message ?: WorkbenchMessageUi.ReviewLoadFailed,
                        ),
                )
            }
        }
        else ->
            mutableUiStateFlow().update {
                it.copy(
                    step =
                        WorkbenchStepUi.ReviewFailed(
                            message = message ?: WorkbenchMessageUi.ReviewLoadFailed,
                        ),
                )
            }
    }
}

internal fun WorkbenchViewModel.applyReview(
    summary: CacEnvironmentApprovalSummary,
    message: WorkbenchMessageUi? = null,
    fallback: WorkbenchReviewUi? = null,
) {
    val preserved = if (fallback != null) summary.preservingBlankFields(fallback) else summary
    pendingRevisionToken =
        (preserved as? CacEnvironmentApprovalSummary.Daemon)?.revisionToken?.takeIf { it.isNotBlank() }
    mutableUiStateFlow().update {
        it.copy(step = WorkbenchStepUi.Review(review = preserved.toReviewUi(), message = message))
    }
    stopPolling()
    maybeStartPolling()
}

internal fun WorkbenchViewModel.maybeStartPolling() {
    if (pollingJob?.isActive == true) return
    val publishing =
        when (val step = mutableUiStateFlow().value.step) {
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
        vmScope.launch {
            while (isActive) {
                delay(WORKBENCH_POLL_INTERVAL_MS)
                if (!pollOnce()) break
            }
        }
}

internal fun WorkbenchViewModel.stopPolling() {
    pollingJob?.cancel()
    pollingJob = null
    pollConsecutiveFailures = 0
}

internal suspend fun WorkbenchViewModel.pollOnce(): Boolean {
    val step = mutableUiStateFlow().value.step
    if (step is WorkbenchStepUi.Review) return pollReviewStep(step)
    if (step is WorkbenchStepUi.Setup) return pollSetupStep()
    return false
}

internal fun WorkbenchViewModel.reportRemoteFailure(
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
