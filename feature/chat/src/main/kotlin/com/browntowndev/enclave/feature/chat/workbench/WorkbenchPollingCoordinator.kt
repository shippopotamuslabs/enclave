package com.browntowndev.enclave.feature.chat.workbench

import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.feature.chat.toEnvironmentRowUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Publishing-state polling for the workbench (ENC-1377): owns the polling
 * job and its consecutive-failure count, and polls whichever step is
 * current (review or setup environment list) until the step leaves the
 * publishing state or the failure cap is reached.
 */
internal class WorkbenchPollingCoordinator(
    private val environmentDeps: WorkbenchEnvironmentDeps,
    private val sharedState: WorkbenchSharedState,
    private val scope: CoroutineScope,
) {
    private var pollingJob: Job? = null
    private var pollConsecutiveFailures: Int = 0

    internal fun maybeStartPolling() {
        if (pollingJob?.isActive == true) return
        val publishing =
            when (val step = sharedState._uiState.value.step) {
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
            scope.launch {
                while (isActive) {
                    delay(WORKBENCH_POLL_INTERVAL_MS)
                    if (!pollOnce()) break
                }
            }
    }

    internal fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
        pollConsecutiveFailures = 0
    }

    internal suspend fun pollOnce(): Boolean {
        val step = sharedState._uiState.value.step
        if (step is WorkbenchStepUi.Review) return pollReviewStep(step)
        if (step is WorkbenchStepUi.Setup) return pollSetupStep()
        return false
    }

    internal fun recordPollFailure(error: CacRemoteException): Boolean {
        if (pollConsecutiveFailures == 0) {
            sharedState.reportRemoteFailure(WORKBENCH_POLL_OPERATION, "Workbench poll failed", error)
        }
        pollConsecutiveFailures++
        return pollConsecutiveFailures >= WORKBENCH_POLL_MAX_CONSECUTIVE_FAILURES
    }

    internal suspend fun pollReviewStep(step: WorkbenchStepUi.Review): Boolean {
        val currentReview = step.review
        val reviewName = currentReview.name
        if (sharedState.activeOperation != null) {
            return currentReview.status == CacEnvironmentReviewStatusUi.Publishing
        }
        return when (val result = environmentDeps.getEnvironmentForApproval(reviewName)) {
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

    internal fun applyReviewPollSuccess(
        summary: CacEnvironmentApprovalSummary,
        reviewName: String,
    ): Boolean {
        pollConsecutiveFailures = 0
        val discardedStatus = summary.toReviewUi().status
        val latestStep = sharedState._uiState.value.step as? WorkbenchStepUi.Review
        if (isReviewPollStale(latestStep, reviewName)) {
            // Snapshot raced a new operation or navigation: discard it
            // and continue from its status without applying it.
            return discardedStatus == CacEnvironmentReviewStatusUi.Publishing
        }
        val latestReview = latestStep?.review
            ?: return discardedStatus == CacEnvironmentReviewStatusUi.Publishing
        val preserved = summary.preservingBlankFields(latestReview)
        sharedState.pendingRevisionToken =
            (preserved as? CacEnvironmentApprovalSummary.Daemon)?.revisionToken?.takeIf { it.isNotBlank() }
        val refreshed = preserved.toReviewUi()
        sharedState._uiState.update { state ->
            val current = state.step as? WorkbenchStepUi.Review ?: return@update state
            if (current.review.name != reviewName) return@update state
            state.copy(step = current.copy(review = refreshed))
        }
        return refreshed.status == CacEnvironmentReviewStatusUi.Publishing
    }

    private fun isReviewPollStale(
        latestStep: WorkbenchStepUi.Review?,
        reviewName: String,
    ): Boolean = sharedState.activeOperation != null || latestStep?.review?.name != reviewName

    internal fun applyReviewPollNotFound(reviewName: String): Boolean {
        pollConsecutiveFailures = 0
        val stillSameReview =
            (sharedState._uiState.value.step as? WorkbenchStepUi.Review)?.review?.name == reviewName
        if (stillSameReview) {
            sharedState._uiState.update {
                it.copy(step = WorkbenchStepUi.ReviewFailed(message = WorkbenchMessageUi.ReviewNotFound))
            }
        }
        return false
    }

    internal suspend fun pollSetupStep(): Boolean =
        when (val result = environmentDeps.listEnvironments()) {
            is CacEnvironmentResult.Success -> applySetupPollSuccess(result.value)
            is CacEnvironmentResult.RemoteFailure ->
                !recordPollFailure(result.error) && sharedState._uiState.value.step is WorkbenchStepUi.Setup
            else -> {
                pollConsecutiveFailures = 0
                false
            }
        }

    internal fun applySetupPollSuccess(
        summaries: List<CacEnvironmentApprovalSummary>,
    ): Boolean {
        pollConsecutiveFailures = 0
        val rows = summaries.map { it.toEnvironmentRowUi() }
        val publishing = rows.any { it.status == CacEnvironmentReviewStatusUi.Publishing }
        sharedState._uiState.update { state ->
            val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
            state.copy(step = setup.copy(environments = WorkbenchEnvironmentListUiState.Ready(rows)))
        }
        return publishing && sharedState._uiState.value.step is WorkbenchStepUi.Setup
    }
}
