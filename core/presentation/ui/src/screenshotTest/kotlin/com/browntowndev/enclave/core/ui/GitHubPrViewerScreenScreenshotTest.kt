package com.browntowndev.enclave.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.core.ui.cac.GitHubPrLoadUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrPositionUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerActions
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerContentUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerScreen
import com.browntowndev.enclave.core.ui.cac.toViewerUi
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestMergeability
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestRef
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail

private val viewerCopy =
    GitHubPrViewerCopy(
        title = "Pull request",
        loading = "Loading pull request",
        empty = "No pull request for this session",
        truncated = "This pull request diff is truncated",
        bodyTruncated = "This pull request description is truncated",
        header = headerCopy,
        checks = checksCopy,
        review = reviewCopy,
        merge = mergeCopy,
        diffList = gitHubPrFileDiffListCopy.copy(headingLine = { count -> "Files changed · $count" }),
    )

private val populatedState =
    GitHubPrLoadUi.Ready(
        GitHubSessionPullRequestDetail(
            pullRequest = GitHubPrFixtures.mergeReadyPullRequest,
            diffs = GitHubPrFixtures.mergeReadyDiffs,
            checksAndReview = GitHubPrFixtures.passingChecksAndReview,
            truncated = true,
            bodyTruncated = true,
        ).toViewerUi(expandedPaths = GitHubPrFixtures.mergeReadyDiffs.map { it.path }.toSet()),
    )

private val checksFailingState =
    GitHubPrLoadUi.Ready(
        GitHubSessionPullRequestDetail(
            pullRequest = GitHubPrFixtures.mergeBlockedPullRequest,
            diffs = GitHubPrFixtures.mergeReadyDiffs,
            checksAndReview = GitHubPrFixtures.failingChecksAndReview,
        ).toViewerUi(),
    )

private val mergeBlockedState =
    GitHubPrLoadUi.Ready(
        GitHubSessionPullRequestDetail(
            pullRequest =
                GitHubPrFixtures.mergeReadyPullRequest.copy(
                    mergeability = GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.REVIEW_REQUIRED),
                ),
            diffs = GitHubPrFixtures.mergeReadyDiffs,
            checksAndReview = GitHubPrFixtures.passingChecksAndReview,
        ).toViewerUi(),
    )

private val mergeReadyState =
    GitHubPrLoadUi.Ready(
        GitHubSessionPullRequestDetail(
            pullRequest = GitHubPrFixtures.mergeReadyPullRequest,
            diffs = GitHubPrFixtures.mergeReadyDiffs,
            checksAndReview = GitHubPrFixtures.passingChecksAndReview,
        ).toViewerUi(expandedPaths = setOf("README.md")),
    )

private val positionState =
    GitHubPrLoadUi.Ready(
        GitHubSessionPullRequestDetail(
            pullRequest =
                GitHubPrFixtures.mergeReadyPullRequest.copy(
                    ref = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, 579),
                    title = "feat(chat): gate the working-diff screen on session state",
                    state = GitHubPullRequestState.MERGED,
                    mergeability = GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.ALREADY_MERGED),
                ),
            diffs = GitHubPrFixtures.mergeReadyDiffs,
            checksAndReview = GitHubPrFixtures.passingChecksAndReview,
        ).toViewerUi(position = GitHubPrPositionUi(index = 3, total = 6)),
    )

private val emptyState = GitHubPrLoadUi.Empty

@Composable
private fun ViewerPreview(state: GitHubPrLoadUi<GitHubPrViewerContentUi>) {
    GitHubPrViewerScreen(
        state = state,
        copy = viewerCopy,
        actions = GitHubPrViewerActions(),
        onBackClick = {},
    )
}

@Composable
private fun ViewerThemedPreview(
    darkTheme: Boolean,
    state: GitHubPrLoadUi<GitHubPrViewerContentUi>,
) {
    ThemedSample(darkTheme = darkTheme) {
        ViewerPreview(state)
    }
}

@PreviewTest
@Preview(name = "PR Viewer Populated Tonal Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerPopulatedTonalLightPreview() {
    ViewerThemedPreview(false, populatedState)
}

@PreviewTest
@Preview(name = "PR Viewer Populated Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 1400)
@Composable
fun GitHubPrViewerPopulatedTonalDarkPreview() {
    ViewerThemedPreview(true, populatedState)
}

@PreviewTest
@Preview(name = "PR Viewer Checks Failing Tonal Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerChecksFailingTonalLightPreview() {
    ViewerThemedPreview(false, checksFailingState)
}

@PreviewTest
@Preview(name = "PR Viewer Checks Failing Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 1400)
@Composable
fun GitHubPrViewerChecksFailingTonalDarkPreview() {
    ViewerThemedPreview(true, checksFailingState)
}

@PreviewTest
@Preview(name = "PR Viewer Merge Blocked Tonal Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerMergeBlockedTonalLightPreview() {
    ViewerThemedPreview(false, mergeBlockedState)
}

@PreviewTest
@Preview(name = "PR Viewer Merge Blocked Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 1400)
@Composable
fun GitHubPrViewerMergeBlockedTonalDarkPreview() {
    ViewerThemedPreview(true, mergeBlockedState)
}

@PreviewTest
@Preview(name = "PR Viewer Merge Ready Tonal Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerMergeReadyTonalLightPreview() {
    ViewerThemedPreview(false, mergeReadyState)
}

@PreviewTest
@Preview(name = "PR Viewer Merge Ready Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 1400)
@Composable
fun GitHubPrViewerMergeReadyTonalDarkPreview() {
    ViewerThemedPreview(true, mergeReadyState)
}

@PreviewTest
@Preview(name = "PR Viewer Position Tonal Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerPositionTonalLightPreview() {
    ViewerThemedPreview(false, positionState)
}

@PreviewTest
@Preview(name = "PR Viewer Position Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 1400)
@Composable
fun GitHubPrViewerPositionTonalDarkPreview() {
    ViewerThemedPreview(true, positionState)
}

@PreviewTest
@Preview(name = "PR Viewer Empty Tonal Light", showBackground = true, heightDp = 400)
@Composable
fun GitHubPrViewerEmptyTonalLightPreview() {
    ViewerThemedPreview(false, emptyState)
}

@PreviewTest
@Preview(name = "PR Viewer Empty Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 400)
@Composable
fun GitHubPrViewerEmptyTonalDarkPreview() {
    ViewerThemedPreview(true, emptyState)
}

