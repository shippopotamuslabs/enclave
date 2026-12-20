package com.browntowndev.enclave.core.ui.cac

import androidx.compose.runtime.Immutable

/** Assembled PR viewer load state (ENC-1069). */
@Immutable
sealed interface GitHubPrViewerLoadUi {
    data object Loading : GitHubPrViewerLoadUi

    data object Empty : GitHubPrViewerLoadUi

    data class Failed(
        val message: String,
    ) : GitHubPrViewerLoadUi

    data class Ready(
        val header: GitHubPrHeaderContentUi,
        val checks: GitHubPrChecksContentUi,
        val review: GitHubPrReviewContentUi,
        val merge: GitHubPrMergeContentUi,
        val files: List<GitHubPrFileUi>,
        val diffs: List<GitHubPrFileDiffUi>,
        val truncated: Boolean,
        val bodyTruncated: Boolean,
    ) : GitHubPrViewerLoadUi
}

@Immutable
data class GitHubPrViewerCopy(
    val title: String,
    val loading: String,
    val empty: String,
    val truncated: String,
    val bodyTruncated: String,
    val header: GitHubPrHeaderCopy,
    val checks: GitHubPrChecksCopy,
    val review: GitHubPrReviewCopy,
    val merge: GitHubPrMergeCopy,
    val files: GitHubPrFileListCopy,
    val diffs: GitHubPrDiffCopy,
)

@Immutable
data class GitHubPrViewerActions(
    val onMerge: () -> Unit = {},
    val onFileSelected: (String) -> Unit = {},
    val onToggleExpanded: (String) -> Unit = {},
)
