package com.browntowndev.enclave.core.ui.cac

import androidx.compose.runtime.Immutable

/** Ready payload for the assembled PR viewer (ENC-1069). */
@Immutable
data class GitHubPrViewerContentUi(
    val header: GitHubPrHeaderContentUi,
    val checks: GitHubPrChecksContentUi,
    val review: GitHubPrReviewContentUi,
    val merge: GitHubPrMergeContentUi,
    val rows: List<GitHubPrFileDiffRowUi>,
    val truncated: Boolean,
    val bodyTruncated: Boolean,
)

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
    val diffList: GitHubPrFileDiffListCopy,
)

@Immutable
data class GitHubPrViewerActions(
    val merge: GitHubPrMergeActions = GitHubPrMergeActions(),
    val diffList: GitHubPrFileDiffListActions = GitHubPrFileDiffListActions(),
    val header: GitHubPrHeaderActions = GitHubPrHeaderActions(),
)
