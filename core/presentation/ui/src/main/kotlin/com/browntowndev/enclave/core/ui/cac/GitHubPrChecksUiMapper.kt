package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.GitHubCheckConclusion
import com.browntowndev.enclave.domain.model.cac.GitHubCheckRun
import com.browntowndev.enclave.domain.model.cac.GitHubCheckStatus
import com.browntowndev.enclave.domain.model.cac.GitHubChecksOverall
import com.browntowndev.enclave.domain.model.cac.GitHubChecksSummary
import com.browntowndev.enclave.domain.model.cac.GitHubReviewDecision
import com.browntowndev.enclave.domain.model.cac.GitHubReviewState

fun GitHubChecksSummary.toUi(): GitHubPrChecksContentUi =
    GitHubPrChecksContentUi(
        overall = overall.toUi(),
        runs = runs.map { it.toUi() },
    )

fun GitHubReviewState.toUi(): GitHubPrReviewContentUi =
    GitHubPrReviewContentUi(
        decision = decision.toUi(),
        conversationCount = conversationCount,
        unresolvedConversationCount = unresolvedConversationCount,
    )

private fun GitHubChecksOverall.toUi(): GitHubPrChecksOverallUi =
    when (this) {
        GitHubChecksOverall.NONE -> GitHubPrChecksOverallUi.None
        GitHubChecksOverall.PENDING -> GitHubPrChecksOverallUi.Pending
        GitHubChecksOverall.PASSING -> GitHubPrChecksOverallUi.Passing
        GitHubChecksOverall.FAILING -> GitHubPrChecksOverallUi.Failing
    }

internal fun GitHubCheckRun.toUi(): GitHubPrCheckRunUi =
    GitHubPrCheckRunUi(
        name = name,
        status = status.toUi(),
        conclusion = conclusion?.toUi(),
    )

private fun GitHubCheckStatus.toUi(): GitHubPrCheckStatusUi =
    when (this) {
        GitHubCheckStatus.QUEUED -> GitHubPrCheckStatusUi.Queued
        GitHubCheckStatus.IN_PROGRESS -> GitHubPrCheckStatusUi.InProgress
        GitHubCheckStatus.COMPLETED -> GitHubPrCheckStatusUi.Completed
    }

private fun GitHubCheckConclusion.toUi(): GitHubPrCheckConclusionUi =
    when (this) {
        GitHubCheckConclusion.SUCCESS -> GitHubPrCheckConclusionUi.Success
        GitHubCheckConclusion.FAILURE -> GitHubPrCheckConclusionUi.Failure
        GitHubCheckConclusion.NEUTRAL -> GitHubPrCheckConclusionUi.Neutral
        GitHubCheckConclusion.CANCELLED -> GitHubPrCheckConclusionUi.Cancelled
        GitHubCheckConclusion.SKIPPED -> GitHubPrCheckConclusionUi.Skipped
        GitHubCheckConclusion.TIMED_OUT -> GitHubPrCheckConclusionUi.TimedOut
        GitHubCheckConclusion.ACTION_REQUIRED -> GitHubPrCheckConclusionUi.ActionRequired
        GitHubCheckConclusion.STARTUP_FAILURE -> GitHubPrCheckConclusionUi.StartupFailure
        GitHubCheckConclusion.STALE -> GitHubPrCheckConclusionUi.Stale
    }

internal fun GitHubReviewDecision.toUi(): GitHubPrReviewDecisionUi =
    when (this) {
        GitHubReviewDecision.NONE -> GitHubPrReviewDecisionUi.None
        GitHubReviewDecision.APPROVED -> GitHubPrReviewDecisionUi.Approved
        GitHubReviewDecision.CHANGES_REQUESTED -> GitHubPrReviewDecisionUi.ChangesRequested
        GitHubReviewDecision.REVIEW_REQUIRED -> GitHubPrReviewDecisionUi.ReviewRequired
        GitHubReviewDecision.COMMENTED -> GitHubPrReviewDecisionUi.Commented
    }
