package com.browntowndev.enclave.feature.chat.githubpr

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.cac.GitHubPrCheckConclusionUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrCheckRunUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrCheckStatusUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrChecksCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrChecksOverallUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileDiffListActions
import com.browntowndev.enclave.core.ui.cac.GitHubPrHeaderActions
import com.browntowndev.enclave.core.ui.cac.GitHubPrHeaderCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrLifecycleUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrLoadUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrMergeActions
import com.browntowndev.enclave.core.ui.cac.GitHubPrMergeBlockReasonUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrMergeCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrReviewCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrReviewDecisionUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerActions
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerScreen
import com.browntowndev.enclave.feature.chat.CacAccessGate
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.R

/** Hosts the in-app pull-request viewer for the active chat's CAC session (ENC-1428: [prNumber] selects the PR). */
@Composable
fun GitHubPrViewerRoute(
    chatId: String?,
    prNumber: Int?,
    onNavigateBack: () -> Unit,
    onOpenPrSwitcher: () -> Unit = {},
    viewModel: GitHubPrViewerViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(uiState.signedOut) {
        if (uiState.signedOut) onNavigateBack()
    }
    LaunchedEffect(chatId, prNumber, uiState.access) {
        if (uiState.access == CacAccessUi.Live) viewModel.load(chatId, prNumber)
    }
    CacAccessGate(
        access = uiState.access,
        title = stringResource(R.string.cac_github_pr_title),
        onBack = onNavigateBack,
    ) {
        val copy = gitHubPrViewerCopy()
        val screenState =
            when (val state = uiState.screen) {
                GitHubPrViewerScreenState.Loading -> GitHubPrLoadUi.Loading
                GitHubPrViewerScreenState.Empty -> GitHubPrLoadUi.Empty
                is GitHubPrViewerScreenState.Ready -> GitHubPrLoadUi.Ready(state.content)
                is GitHubPrViewerScreenState.Failed -> GitHubPrLoadUi.Failed(failureMessage(state.reason))
            }
        GitHubPrViewerScreen(
            state = screenState,
            copy = copy,
            actions =
                GitHubPrViewerActions(
                    merge = GitHubPrMergeActions(onMerge = viewModel::onMerge),
                    diffList = GitHubPrFileDiffListActions(onToggleExpanded = viewModel::onToggleExpanded),
                    header = GitHubPrHeaderActions(onOpenPrSwitcher = onOpenPrSwitcher),
                ),
            onBackClick = onNavigateBack,
        )
    }
}

@Composable
private fun gitHubPrViewerCopy(): GitHubPrViewerCopy {
    val resources = LocalResources.current
    return GitHubPrViewerCopy(
        title = stringResource(R.string.cac_github_pr_title),
        loading = stringResource(R.string.cac_github_pr_loading),
        empty = stringResource(R.string.cac_github_pr_empty),
        truncated = stringResource(R.string.cac_github_pr_truncated),
        bodyTruncated = stringResource(R.string.cac_github_pr_body_truncated),
        header = headerCopy(resources),
        checks = checksCopy(resources),
        review = reviewCopy(resources),
        merge = mergeCopy(resources),
        diffList =
            gitHubPrFileDiffListCopy(
                empty = stringResource(R.string.cac_github_pr_diff_empty),
                headingLine = { count -> resources.getString(R.string.cac_github_pr_files_changed, count) },
            ),
    )
}

@Composable
private fun headerCopy(resources: Resources): GitHubPrHeaderCopy =
    GitHubPrHeaderCopy(
        title = stringResource(R.string.cac_github_pr_title),
        loading = stringResource(R.string.cac_github_pr_loading),
        empty = stringResource(R.string.cac_github_pr_empty),
        authorLine = { login -> resources.getString(R.string.cac_github_pr_author, login) },
        identityLine = { slug, number -> resources.getString(R.string.cac_github_pr_identity, slug, number) },
        branchLine = { head, base -> resources.getString(R.string.cac_github_pr_branches, head, base) },
        stateLabel = { state ->
            resources.getString(
                when (state) {
                    GitHubPrLifecycleUi.Open -> R.string.cac_github_pr_state_open
                    GitHubPrLifecycleUi.Closed -> R.string.cac_github_pr_state_closed
                    GitHubPrLifecycleUi.Merged -> R.string.cac_github_pr_state_merged
                },
            )
        },
        positionLine = { index, total -> resources.getString(R.string.cac_github_pr_position, index, total) },
        switcherLabel = stringResource(R.string.cac_github_pr_switcher),
    )

@Composable
private fun checksCopy(resources: Resources): GitHubPrChecksCopy =
    GitHubPrChecksCopy(
        title = stringResource(R.string.cac_github_pr_checks),
        loading = stringResource(R.string.cac_github_pr_checks_loading),
        empty = stringResource(R.string.cac_github_pr_checks_empty),
        overallLabel = { overall ->
            resources.getString(
                when (overall) {
                    GitHubPrChecksOverallUi.None -> R.string.cac_github_pr_checks_none
                    GitHubPrChecksOverallUi.Pending -> R.string.cac_github_pr_checks_pending
                    GitHubPrChecksOverallUi.Passing -> R.string.cac_github_pr_checks_passing
                    GitHubPrChecksOverallUi.Failing -> R.string.cac_github_pr_checks_failing
                },
            )
        },
        runLabel = { run ->
            resources.getString(R.string.cac_github_pr_check_run, run.name, runStatus(resources, run))
        },
    )

@Composable
private fun reviewCopy(resources: Resources): GitHubPrReviewCopy =
    GitHubPrReviewCopy(
        title = stringResource(R.string.cac_github_pr_review),
        loading = stringResource(R.string.cac_github_pr_review_loading),
        empty = stringResource(R.string.cac_github_pr_review_empty),
        decisionLabel = { decision ->
            resources.getString(
                when (decision) {
                    GitHubPrReviewDecisionUi.None -> R.string.cac_github_pr_review_none
                    GitHubPrReviewDecisionUi.Approved -> R.string.cac_github_pr_review_approved
                    GitHubPrReviewDecisionUi.ChangesRequested -> R.string.cac_github_pr_review_changes
                    GitHubPrReviewDecisionUi.ReviewRequired -> R.string.cac_github_pr_review_required
                    GitHubPrReviewDecisionUi.Commented -> R.string.cac_github_pr_review_commented
                },
            )
        },
        conversationLine = { total, unresolved ->
            resources.getString(R.string.cac_github_pr_conversations, unresolved, total)
        },
    )

@Composable
private fun mergeCopy(resources: Resources): GitHubPrMergeCopy =
    GitHubPrMergeCopy(
        title = stringResource(R.string.cac_github_pr_merge),
        loading = stringResource(R.string.cac_github_pr_merge_loading),
        empty = stringResource(R.string.cac_github_pr_merge_empty),
        mergeAction = stringResource(R.string.cac_github_pr_merge_action),
        blockedLabel = { reason -> resources.getString(blockedReasonRes(reason)) },
    )

private fun blockedReasonRes(reason: GitHubPrMergeBlockReasonUi): Int =
    when (reason) {
        GitHubPrMergeBlockReasonUi.Draft -> R.string.cac_github_pr_block_draft
        GitHubPrMergeBlockReasonUi.Conflicts -> R.string.cac_github_pr_block_conflicts
        GitHubPrMergeBlockReasonUi.ChecksFailing -> R.string.cac_github_pr_block_checks
        GitHubPrMergeBlockReasonUi.ReviewRequired -> R.string.cac_github_pr_block_review
        GitHubPrMergeBlockReasonUi.ChangesRequested -> R.string.cac_github_pr_block_changes
        GitHubPrMergeBlockReasonUi.Behind -> R.string.cac_github_pr_block_behind
        GitHubPrMergeBlockReasonUi.Unstable -> R.string.cac_github_pr_block_unstable
        GitHubPrMergeBlockReasonUi.Closed -> R.string.cac_github_pr_block_closed
        GitHubPrMergeBlockReasonUi.AlreadyMerged -> R.string.cac_github_pr_block_merged
        GitHubPrMergeBlockReasonUi.Unknown -> R.string.cac_github_pr_block_unknown
    }

private fun runStatus(
    resources: Resources,
    run: GitHubPrCheckRunUi,
): String =
    resources.getString(
        when (run.status) {
            GitHubPrCheckStatusUi.Queued -> R.string.cac_github_pr_check_queued
            GitHubPrCheckStatusUi.InProgress -> R.string.cac_github_pr_check_running
            GitHubPrCheckStatusUi.Completed ->
                when (run.conclusion) {
                    GitHubPrCheckConclusionUi.Success -> R.string.cac_github_pr_check_passed
                    GitHubPrCheckConclusionUi.Failure -> R.string.cac_github_pr_check_failed
                    GitHubPrCheckConclusionUi.Neutral -> R.string.cac_github_pr_check_neutral
                    GitHubPrCheckConclusionUi.Cancelled -> R.string.cac_github_pr_check_cancelled
                    GitHubPrCheckConclusionUi.Skipped -> R.string.cac_github_pr_check_skipped
                    GitHubPrCheckConclusionUi.TimedOut -> R.string.cac_github_pr_check_timed_out
                    GitHubPrCheckConclusionUi.ActionRequired -> R.string.cac_github_pr_check_action
                    GitHubPrCheckConclusionUi.StartupFailure -> R.string.cac_github_pr_check_startup
                    GitHubPrCheckConclusionUi.Stale -> R.string.cac_github_pr_check_stale
                    null -> R.string.cac_github_pr_check_completed
                }
        },
    )

@Composable
private fun failureMessage(reason: GitHubPrViewerFailureUi): String =
    when (reason) {
        GitHubPrViewerFailureUi.MissingChat -> stringResource(R.string.cac_github_pr_error_missing_chat)
        GitHubPrViewerFailureUi.UnknownSession -> stringResource(R.string.cac_github_pr_error_unknown_session)
        GitHubPrViewerFailureUi.NotConnected -> stringResource(R.string.cac_github_pr_error_not_connected)
        GitHubPrViewerFailureUi.NoBoundRepository -> stringResource(R.string.cac_github_pr_error_no_repo)
        GitHubPrViewerFailureUi.NoHeadBranch -> stringResource(R.string.cac_github_pr_error_no_branch)
        GitHubPrViewerFailureUi.DaemonError -> stringResource(R.string.cac_github_pr_error_daemon)
    }
