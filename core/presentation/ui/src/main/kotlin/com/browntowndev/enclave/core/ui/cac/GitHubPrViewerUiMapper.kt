package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail

/** Maps a session PR detail snapshot onto the assembled viewer model (ENC-1427). */
fun GitHubSessionPullRequestDetail.toViewerUi(expandedPaths: Set<String> = emptySet()): GitHubPrViewerContentUi {
    val diffsByPath = diffs.associateBy { it.path }
    val filePaths = pullRequest.files.map { it.path }.toSet()
    val rows =
        pullRequest.files.map { file ->
            file.toRowUi(diff = diffsByPath[file.path], expanded = file.path in expandedPaths)
        } +
            diffs.filter { it.path !in filePaths }.map { it.toRowUi(expanded = it.path in expandedPaths) }
    return GitHubPrViewerContentUi(
        header = pullRequest.toHeaderUi(),
        checks = checksAndReview.checks.toUi(),
        review = checksAndReview.review.toUi(),
        merge = pullRequest.toMergeUi(),
        rows = rows,
        truncated = truncated,
        bodyTruncated = bodyTruncated,
    )
}
