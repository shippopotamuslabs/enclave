package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail

/** Maps a session PR detail snapshot onto the assembled viewer model (ENC-1427). [position] is the 1-based list position (ENC-1428). */
fun GitHubSessionPullRequestDetail.toViewerUi(
    expandedPaths: Set<String> = emptySet(),
    position: GitHubPrPositionUi? = null,
): GitHubPrViewerContentUi {
    val uniqueFiles = pullRequest.files.distinctBy { it.path }
    val uniqueDiffs = diffs.distinctBy { it.path }
    val diffsByPath = uniqueDiffs.associateBy { it.path }
    val filePaths = uniqueFiles.map { it.path }.toSet()
    val rows =
        uniqueFiles.map { file ->
            file.toRowUi(diff = diffsByPath[file.path], expanded = file.path in expandedPaths)
        } +
            uniqueDiffs.filter { it.path !in filePaths }.map { it.toRowUi(expanded = it.path in expandedPaths) }
    return GitHubPrViewerContentUi(
        header = pullRequest.toHeaderUi(position = position),
        checks = checksAndReview.checks.toUi(),
        review = checksAndReview.review.toUi(),
        merge = pullRequest.toMergeUi(),
        rows = rows,
        truncated = truncated,
        bodyTruncated = bodyTruncated,
    )
}
