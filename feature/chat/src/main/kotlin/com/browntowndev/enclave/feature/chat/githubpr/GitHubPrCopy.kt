package com.browntowndev.enclave.feature.chat.githubpr

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.browntowndev.enclave.core.ui.cac.GitHubPrDiffCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileListCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileStatusUi
import com.browntowndev.enclave.feature.chat.R

/** Shared file-list copy for the pull-request viewer and the working-diff screen. */
@Composable
internal fun gitHubPrFileListCopy(empty: String): GitHubPrFileListCopy {
    val resources = LocalResources.current
    return GitHubPrFileListCopy(
        title = stringResource(R.string.cac_working_diff_files),
        loading = stringResource(R.string.cac_working_diff_loading),
        empty = empty,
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
    )
}

/** Shared diff copy for the pull-request viewer and the working-diff screen. */
@Composable
internal fun gitHubPrDiffCopy(empty: String): GitHubPrDiffCopy =
    GitHubPrDiffCopy(
        title = stringResource(R.string.cac_working_diff_diff),
        loading = stringResource(R.string.cac_working_diff_loading),
        empty = empty,
        expandAction = stringResource(R.string.cac_working_diff_expand),
        collapseAction = stringResource(R.string.cac_working_diff_collapse),
        truncated = stringResource(R.string.cac_working_diff_file_truncated),
    )
