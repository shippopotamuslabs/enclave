package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.DiffHunk
import com.browntowndev.enclave.domain.model.cac.DiffLine
import com.browntowndev.enclave.domain.model.cac.DiffLineKind
import com.browntowndev.enclave.domain.model.cac.GitHubCheckConclusion
import com.browntowndev.enclave.domain.model.cac.GitHubCheckRun
import com.browntowndev.enclave.domain.model.cac.GitHubCheckStatus
import com.browntowndev.enclave.domain.model.cac.GitHubReviewDecision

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

internal fun DiffHunk.toUi(): GitHubPrDiffHunkUi =
    GitHubPrDiffHunkUi(header = header, lines = lines.map { it.toUi() })

internal fun DiffLine.toUi(): GitHubPrDiffLineUi =
    GitHubPrDiffLineUi(
        kind =
            when (kind) {
                DiffLineKind.CONTEXT -> GitHubPrDiffLineKindUi.Context
                DiffLineKind.ADDED -> GitHubPrDiffLineKindUi.Added
                DiffLineKind.REMOVED -> GitHubPrDiffLineKindUi.Removed
            },
        text = text,
        oldLineNumber = oldLineNumber,
        newLineNumber = newLineNumber,
    )
