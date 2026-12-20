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
import com.browntowndev.enclave.core.ui.cac.GitHubPrDiffActions
import com.browntowndev.enclave.core.ui.cac.GitHubPrDiffCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileListCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileStatusUi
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
import com.browntowndev.enclave.feature.chat.R

/** Hosts the in-app pull-request viewer for the active chat's CAC session. */
@Composable
fun GitHubPrViewerRoute(
    chatId: String?,
    onNavigateBack: () -> Unit,
    viewModel: GitHubPrViewerViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(chatId) {
        viewModel.load(chatId)
    }
    val copy = gitHubPrViewerCopy()
    val screenState =
        when (val state = uiState) {
            GitHubPrViewerScreenState.Loading -> GitHubPrLoadUi.Loading
            is GitHubPrViewerScreenState.Loaded -> state.load
            is GitHubPrViewerScreenState.Failed -> GitHubPrLoadUi.Failed(failureMessage(state.reason))
        }
    GitHubPrViewerScreen(
        state = screenState,
        copy = copy,
        actions =
            GitHubPrViewerActions(
                merge = GitHubPrMergeActions(onMerge = viewModel::onMerge),
                diffs = GitHubPrDiffActions(onToggleExpanded = viewModel::onToggleExpanded),
            ),
        onBackClick = onNavigateBack,
    )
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
        header =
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
            ),
        checks =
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
            ),
        review =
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
            ),
        merge =
            GitHubPrMergeCopy(
                title = stringResource(R.string.cac_github_pr_merge),
                loading = stringResource(R.string.cac_github_pr_merge_loading),
                empty = stringResource(R.string.cac_github_pr_merge_empty),
                mergeAction = stringResource(R.string.cac_github_pr_merge_action),
                blockedLabel = { reason -> resources.getString(blockedReasonRes(reason)) },
            ),
        files =
            GitHubPrFileListCopy(
                title = stringResource(R.string.cac_working_diff_files),
                loading = stringResource(R.string.cac_working_diff_loading),
                empty = stringResource(R.string.cac_github_pr_files_empty),
                statusLabel = { status ->
                    resources.getString(
                        when (status) {
                            GitHubPrFileStatusUi.Added -> R.string.cac_working_diff_status_added
                            GitHubPrFileStatusUi.Removed -> R.string.cac_working_diff_status_removed
                            GitHubPrFileStatusUi.Modified -> R.string.cac_working_diff_status_modified
                            GitHubPrFileStatusUi.Renamed -> R.string.cac_working_diff_status_renamed
                            GitHubPrFileStatusUi.Copied -> R.string.cac_working_diff_status_copied
                            GitHubPrFileStatusUi.Changed -> R.string.cac_working_diff_status_changed
                            GitHubPrFileStatusUi.Unchanged -> R.string.cac_working_diff_status_unchanged
                        },
                    )
                },
                countsLine = { additions, deletions ->
                    resources.getString(R.string.cac_working_diff_counts, additions, deletions)
                },
                renamedLine = { previous -> resources.getString(R.string.cac_working_diff_renamed, previous) },
            ),
        diffs =
            GitHubPrDiffCopy(
                title = stringResource(R.string.cac_working_diff_diff),
                loading = stringResource(R.string.cac_working_diff_loading),
                empty = stringResource(R.string.cac_github_pr_diff_empty),
                expandAction = stringResource(R.string.cac_working_diff_expand),
                collapseAction = stringResource(R.string.cac_working_diff_collapse),
                truncated = stringResource(R.string.cac_working_diff_file_truncated),
            ),
    )
}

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
