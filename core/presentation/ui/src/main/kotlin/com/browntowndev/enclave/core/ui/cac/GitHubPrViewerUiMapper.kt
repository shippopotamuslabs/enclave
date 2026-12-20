package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail

/** Maps a session PR detail snapshot onto the assembled viewer model. */
fun GitHubSessionPullRequestDetail.toViewerUi(expandedPaths: Set<String> = emptySet()): GitHubPrViewerLoadUi.Ready =
    GitHubPrViewerLoadUi.Ready(
        header = pullRequest.toHeaderUi(),
        checks = checksAndReview.checks.toUi(),
        review = checksAndReview.review.toUi(),
        merge = pullRequest.toMergeUi(),
        files = pullRequest.files.map { it.toUi() },
        diffs = diffs.map { it.toUi().copy(expanded = it.path in expandedPaths) },
        truncated = truncated,
        bodyTruncated = bodyTruncated,
    )
