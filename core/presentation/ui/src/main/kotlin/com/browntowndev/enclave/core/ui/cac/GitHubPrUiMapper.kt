package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.GitHubCheckConclusion
import com.browntowndev.enclave.domain.model.cac.GitHubCheckRun
import com.browntowndev.enclave.domain.model.cac.GitHubCheckStatus
import com.browntowndev.enclave.domain.model.cac.GitHubChecksOverall
import com.browntowndev.enclave.domain.model.cac.GitHubChecksSummary
import com.browntowndev.enclave.domain.model.cac.GitHubDiffHunk
import com.browntowndev.enclave.domain.model.cac.GitHubDiffLine
import com.browntowndev.enclave.domain.model.cac.GitHubDiffLineKind
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFile
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFileStatus
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestMergeability
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.domain.model.cac.GitHubReviewDecision
import com.browntowndev.enclave.domain.model.cac.GitHubReviewState

/** Maps Slice 1 PR domain values onto presentation models for the viewer components. */
fun GitHubPullRequest.toHeaderUi(): GitHubPrHeaderContentUi =
    GitHubPrHeaderContentUi(
        title = title,
        body = body,
        authorLogin = authorLogin,
        state = state.toUi(),
        repoSlug = ref.repoSlug,
        number = ref.number,
        baseBranch = baseBranch,
        headBranch = headBranch,
    )

fun GitHubPullRequest.toMergeUi(): GitHubPrMergeContentUi =
    when (val current = mergeability) {
        GitHubPullRequestMergeability.Mergeable ->
            when (state) {
                GitHubPullRequestState.OPEN -> GitHubPrMergeContentUi.Ready
                GitHubPullRequestState.MERGED ->
                    GitHubPrMergeContentUi.Blocked(GitHubPrMergeBlockReasonUi.AlreadyMerged)
                GitHubPullRequestState.CLOSED ->
                    GitHubPrMergeContentUi.Blocked(GitHubPrMergeBlockReasonUi.Closed)
            }
        is GitHubPullRequestMergeability.Blocked ->
            GitHubPrMergeContentUi.Blocked(current.reason.toUi())
        GitHubPullRequestMergeability.Unknown ->
            GitHubPrMergeContentUi.Blocked(GitHubPrMergeBlockReasonUi.Unknown)
    }

fun GitHubPullRequestFile.toUi(): GitHubPrFileUi =
    GitHubPrFileUi(
        path = path,
        status = status.toUi(),
        additions = additions,
        deletions = deletions,
        previousPath = previousPath,
    )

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

fun GitHubFileDiff.toUi(): GitHubPrFileDiffUi =
    GitHubPrFileDiffUi(
        path = path,
        hunks = hunks.map { it.toUi() },
        truncated = truncated,
    )

private fun GitHubPullRequestState.toUi(): GitHubPrLifecycleUi =
    when (this) {
        GitHubPullRequestState.OPEN -> GitHubPrLifecycleUi.Open
        GitHubPullRequestState.CLOSED -> GitHubPrLifecycleUi.Closed
        GitHubPullRequestState.MERGED -> GitHubPrLifecycleUi.Merged
    }

private fun GitHubMergeBlockReason.toUi(): GitHubPrMergeBlockReasonUi =
    when (this) {
        GitHubMergeBlockReason.DRAFT -> GitHubPrMergeBlockReasonUi.Draft
        GitHubMergeBlockReason.CONFLICTS -> GitHubPrMergeBlockReasonUi.Conflicts
        GitHubMergeBlockReason.CHECKS_FAILING -> GitHubPrMergeBlockReasonUi.ChecksFailing
        GitHubMergeBlockReason.REVIEW_REQUIRED -> GitHubPrMergeBlockReasonUi.ReviewRequired
        GitHubMergeBlockReason.CHANGES_REQUESTED -> GitHubPrMergeBlockReasonUi.ChangesRequested
        GitHubMergeBlockReason.BEHIND -> GitHubPrMergeBlockReasonUi.Behind
        GitHubMergeBlockReason.UNSTABLE -> GitHubPrMergeBlockReasonUi.Unstable
        GitHubMergeBlockReason.CLOSED -> GitHubPrMergeBlockReasonUi.Closed
        GitHubMergeBlockReason.ALREADY_MERGED -> GitHubPrMergeBlockReasonUi.AlreadyMerged
        GitHubMergeBlockReason.UNKNOWN -> GitHubPrMergeBlockReasonUi.Unknown
    }

private fun GitHubPullRequestFileStatus.toUi(): GitHubPrFileStatusUi =
    when (this) {
        GitHubPullRequestFileStatus.ADDED -> GitHubPrFileStatusUi.Added
        GitHubPullRequestFileStatus.REMOVED -> GitHubPrFileStatusUi.Removed
        GitHubPullRequestFileStatus.MODIFIED -> GitHubPrFileStatusUi.Modified
        GitHubPullRequestFileStatus.RENAMED -> GitHubPrFileStatusUi.Renamed
        GitHubPullRequestFileStatus.COPIED -> GitHubPrFileStatusUi.Copied
        GitHubPullRequestFileStatus.CHANGED -> GitHubPrFileStatusUi.Changed
        GitHubPullRequestFileStatus.UNCHANGED -> GitHubPrFileStatusUi.Unchanged
    }

private fun GitHubChecksOverall.toUi(): GitHubPrChecksOverallUi =
    when (this) {
        GitHubChecksOverall.NONE -> GitHubPrChecksOverallUi.None
        GitHubChecksOverall.PENDING -> GitHubPrChecksOverallUi.Pending
        GitHubChecksOverall.PASSING -> GitHubPrChecksOverallUi.Passing
        GitHubChecksOverall.FAILING -> GitHubPrChecksOverallUi.Failing
    }

private fun GitHubCheckRun.toUi(): GitHubPrCheckRunUi =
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

private fun GitHubReviewDecision.toUi(): GitHubPrReviewDecisionUi =
    when (this) {
        GitHubReviewDecision.NONE -> GitHubPrReviewDecisionUi.None
        GitHubReviewDecision.APPROVED -> GitHubPrReviewDecisionUi.Approved
        GitHubReviewDecision.CHANGES_REQUESTED -> GitHubPrReviewDecisionUi.ChangesRequested
        GitHubReviewDecision.REVIEW_REQUIRED -> GitHubPrReviewDecisionUi.ReviewRequired
        GitHubReviewDecision.COMMENTED -> GitHubPrReviewDecisionUi.Commented
    }

private fun GitHubDiffHunk.toUi(): GitHubPrDiffHunkUi =
    GitHubPrDiffHunkUi(header = header, lines = lines.map { it.toUi() })

private fun GitHubDiffLine.toUi(): GitHubPrDiffLineUi =
    GitHubPrDiffLineUi(
        kind =
            when (kind) {
                GitHubDiffLineKind.CONTEXT -> GitHubPrDiffLineKindUi.Context
                GitHubDiffLineKind.ADDED -> GitHubPrDiffLineKindUi.Added
                GitHubDiffLineKind.REMOVED -> GitHubPrDiffLineKindUi.Removed
            },
        text = text,
        oldLineNumber = oldLineNumber,
        newLineNumber = newLineNumber,
    )
