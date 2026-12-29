package com.browntowndev.enclave.feature.chat.workbench

import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.GITHUB_CONNECT_FAILED_COPY
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.feature.chat.handleChatFailure
import com.browntowndev.enclave.feature.chat.toEnvironmentRowUi
import kotlinx.coroutines.flow.update

internal fun WorkbenchViewModel.setupStepForConnection(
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

fun WorkbenchViewModel.onBrowserOpenFailed(error: Exception) {
    errorHandler.handleChatFailure(
        operationName = WORKBENCH_GITHUB_CONNECT_OPERATION,
        userMessage = GITHUB_CONNECT_FAILED_COPY,
        cause = error,
        devMessage = "Workbench GitHub browser open failed (${error.javaClass.simpleName})",
    )
    mutableUiStateFlow().update { state ->
        val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
        // ENC-1338: Empty (connected, zero repositories) surfaces the
        // failure as Failed; it must not read as Disconnected, and
        // Ready/Hidden/Loading stay untouched.
        val next =
            when (setup.repoPicker) {
                is GitHubRepoPickerUiState.Disconnected -> GitHubRepoPickerUiState.Disconnected(GITHUB_CONNECT_FAILED_COPY)
                GitHubRepoPickerUiState.Empty -> GitHubRepoPickerUiState.Failed(GITHUB_CONNECT_FAILED_COPY)
                else -> return@update state
            }
        state.copy(step = setup.copy(repoPicker = next))
    }
}

internal fun WorkbenchViewModel.applyConnectionFailure() {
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

internal suspend fun WorkbenchViewModel.pollReviewStep(step: WorkbenchStepUi.Review): Boolean {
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

internal fun WorkbenchViewModel.applyReviewPollSuccess(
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

internal fun WorkbenchViewModel.isReviewPollStale(
    latestStep: WorkbenchStepUi.Review?,
    reviewName: String,
): Boolean = activeOperation != null || latestStep?.review?.name != reviewName

internal fun WorkbenchViewModel.applyReviewPollNotFound(reviewName: String): Boolean {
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

internal suspend fun WorkbenchViewModel.pollSetupStep(): Boolean =
    when (val result = listEnvironments()) {
        is CacEnvironmentResult.Success -> applySetupPollSuccess(result.value)
        is CacEnvironmentResult.RemoteFailure ->
            !recordPollFailure(result.error) && mutableUiStateFlow().value.step is WorkbenchStepUi.Setup
        else -> {
            pollConsecutiveFailures = 0
            false
        }
    }

internal fun WorkbenchViewModel.applySetupPollSuccess(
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
