package com.browntowndev.enclave.feature.chat.githubpr

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileDiffListCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileStatusUi
import com.browntowndev.enclave.feature.chat.R

/** Shared unified file-diff list copy for the pull-request viewer and the working-diff screen (ENC-1427). The viewer passes [headingLine] (ENC-1428); the working diff keeps its own header. */
@Composable
internal fun gitHubPrFileDiffListCopy(
    empty: String,
    headingLine: ((Int) -> String)? = null,
): GitHubPrFileDiffListCopy {
    val resources = LocalResources.current
    return GitHubPrFileDiffListCopy(
        loading = stringResource(R.string.cac_working_diff_loading),
        empty = empty,
        truncated = stringResource(R.string.cac_working_diff_file_truncated),
        expandAction = stringResource(R.string.cac_working_diff_expand),
        collapseAction = stringResource(R.string.cac_working_diff_collapse),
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
        renamedLine = { previous -> resources.getString(R.string.cac_working_diff_renamed, previous) },
        headingLine = headingLine,
    )
}
