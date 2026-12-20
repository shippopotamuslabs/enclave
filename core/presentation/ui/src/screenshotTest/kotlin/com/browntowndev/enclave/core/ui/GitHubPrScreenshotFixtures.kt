package com.browntowndev.enclave.core.ui

import com.browntowndev.enclave.core.ui.cac.GitHubPrCheckConclusionUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrCheckRunUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrCheckStatusUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrChecksCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrChecksOverallUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrDiffCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileListCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileStatusUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrHeaderCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrLifecycleUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrMergeBlockReasonUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrMergeCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrReviewCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrReviewDecisionUi

internal val headerCopy =
    GitHubPrHeaderCopy(
        title = "Pull request",
        loading = "Loading pull request",
        empty = "No pull request for this session",
        authorLine = { login -> "Opened by $login" },
        identityLine = { slug, number -> "$slug #$number" },
        branchLine = { head, base -> "$head into $base" },
        stateLabel = { state ->
            when (state) {
                GitHubPrLifecycleUi.Open -> "Open"
                GitHubPrLifecycleUi.Closed -> "Closed"
                GitHubPrLifecycleUi.Merged -> "Merged"
            }
        },
    )

internal val checksCopy =
    GitHubPrChecksCopy(
        title = "Checks",
        loading = "Loading checks",
        empty = "No checks reported",
        overallLabel = { overall ->
            when (overall) {
                GitHubPrChecksOverallUi.None -> "No checks"
                GitHubPrChecksOverallUi.Pending -> "Checks pending"
                GitHubPrChecksOverallUi.Passing -> "Checks passing"
                GitHubPrChecksOverallUi.Failing -> "Checks failing"
            }
        },
        runLabel = { run -> "${run.name}: ${runStatus(run)}" },
    )

internal fun runStatus(run: GitHubPrCheckRunUi): String =
    when (run.status) {
        GitHubPrCheckStatusUi.Queued -> "Queued"
        GitHubPrCheckStatusUi.InProgress -> "In progress"
        GitHubPrCheckStatusUi.Completed ->
            when (run.conclusion) {
                GitHubPrCheckConclusionUi.Success -> "Passed"
                GitHubPrCheckConclusionUi.Failure -> "Failed"
                GitHubPrCheckConclusionUi.Neutral -> "Neutral"
                GitHubPrCheckConclusionUi.Cancelled -> "Cancelled"
                GitHubPrCheckConclusionUi.Skipped -> "Skipped"
                GitHubPrCheckConclusionUi.TimedOut -> "Timed out"
                GitHubPrCheckConclusionUi.ActionRequired -> "Action required"
                GitHubPrCheckConclusionUi.StartupFailure -> "Startup failed"
                GitHubPrCheckConclusionUi.Stale -> "Stale"
                null -> "Completed"
            }
    }

internal val reviewCopy =
    GitHubPrReviewCopy(
        title = "Review",
        loading = "Loading review",
        empty = "No review yet",
        decisionLabel = { decision ->
            when (decision) {
                GitHubPrReviewDecisionUi.None -> "No review"
                GitHubPrReviewDecisionUi.Approved -> "Approved"
                GitHubPrReviewDecisionUi.ChangesRequested -> "Changes requested"
                GitHubPrReviewDecisionUi.ReviewRequired -> "Review required"
                GitHubPrReviewDecisionUi.Commented -> "Commented"
            }
        },
        conversationLine = { total, unresolved -> "$unresolved unresolved of $total conversations" },
    )

internal val mergeCopy =
    GitHubPrMergeCopy(
        title = "Merge",
        loading = "Checking merge status",
        empty = "Nothing to merge",
        mergeAction = "Merge pull request",
        blockedLabel = { reason ->
            when (reason) {
                GitHubPrMergeBlockReasonUi.Draft -> "Draft pull requests cannot merge"
                GitHubPrMergeBlockReasonUi.Conflicts -> "Resolve conflicts before merging"
                GitHubPrMergeBlockReasonUi.ChecksFailing -> "Checks are failing"
                GitHubPrMergeBlockReasonUi.ReviewRequired -> "Review is required"
                GitHubPrMergeBlockReasonUi.ChangesRequested -> "Changes were requested"
                GitHubPrMergeBlockReasonUi.Behind -> "Branch is behind the base"
                GitHubPrMergeBlockReasonUi.Unstable -> "Merge status is unstable"
                GitHubPrMergeBlockReasonUi.Closed -> "Pull request is closed"
                GitHubPrMergeBlockReasonUi.AlreadyMerged -> "Pull request is already merged"
                GitHubPrMergeBlockReasonUi.Unknown -> "GitHub has not reported mergeability"
            }
        },
    )

internal val gitHubPrFileListCopy =
    GitHubPrFileListCopy(
        title = "Files",
        loading = "Loading files",
        empty = "No files changed",
        statusLabel = { status ->
            when (status) {
                GitHubPrFileStatusUi.Added -> "Added"
                GitHubPrFileStatusUi.Removed -> "Removed"
                GitHubPrFileStatusUi.Modified -> "Modified"
                GitHubPrFileStatusUi.Renamed -> "Renamed"
                GitHubPrFileStatusUi.Copied -> "Copied"
                GitHubPrFileStatusUi.Changed -> "Changed"
                GitHubPrFileStatusUi.Unchanged -> "Unchanged"
            }
        },
        countsLine = { additions, deletions -> "+$additions -$deletions" },
        renamedLine = { previous -> "Renamed from $previous" },
    )

internal val gitHubPrDiffCopy =
    GitHubPrDiffCopy(
        title = "Diff",
        loading = "Loading diff",
        empty = "No diff to show",
        expandAction = "Show diff",
        collapseAction = "Hide diff",
        truncated = "This diff is truncated",
    )
