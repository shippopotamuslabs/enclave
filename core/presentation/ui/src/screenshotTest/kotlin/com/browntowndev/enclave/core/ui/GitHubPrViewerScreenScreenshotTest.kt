package com.browntowndev.enclave.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.core.ui.cac.GitHubPrLoadUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerActions
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerContentUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerScreen
import com.browntowndev.enclave.core.ui.cac.toViewerUi
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestMergeability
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
        files = gitHubPrFileListCopy,
        diffs = gitHubPrDiffCopy,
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
    themeFamily: EnclaveThemeId,
    state: GitHubPrLoadUi<GitHubPrViewerContentUi>,
) {
    ThemedSample(darkTheme = darkTheme, themeFamily = themeFamily) {
        ViewerPreview(state)
    }
}

@PreviewTest
@Preview(name = "PR Viewer Populated Tonal Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerPopulatedTonalLightPreview() {
    ViewerThemedPreview(false, EnclaveThemeId.Tonal, populatedState)
}

@PreviewTest
@Preview(name = "PR Viewer Populated Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 1400)
@Composable
fun GitHubPrViewerPopulatedTonalDarkPreview() {
    ViewerThemedPreview(true, EnclaveThemeId.Tonal, populatedState)
}

@PreviewTest
@Preview(name = "PR Viewer Populated Neo Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerPopulatedNeoLightPreview() {
    ViewerThemedPreview(false, EnclaveThemeId.NeoBrutalist, populatedState)
}

@PreviewTest
@Preview(name = "PR Viewer Populated Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 1400)
@Composable
fun GitHubPrViewerPopulatedNeoDarkPreview() {
    ViewerThemedPreview(true, EnclaveThemeId.NeoBrutalist, populatedState)
}

@PreviewTest
@Preview(name = "PR Viewer Checks Failing Tonal Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerChecksFailingTonalLightPreview() {
    ViewerThemedPreview(false, EnclaveThemeId.Tonal, checksFailingState)
}

@PreviewTest
@Preview(name = "PR Viewer Checks Failing Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 1400)
@Composable
fun GitHubPrViewerChecksFailingTonalDarkPreview() {
    ViewerThemedPreview(true, EnclaveThemeId.Tonal, checksFailingState)
}

@PreviewTest
@Preview(name = "PR Viewer Checks Failing Neo Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerChecksFailingNeoLightPreview() {
    ViewerThemedPreview(false, EnclaveThemeId.NeoBrutalist, checksFailingState)
}

@PreviewTest
@Preview(name = "PR Viewer Checks Failing Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 1400)
@Composable
fun GitHubPrViewerChecksFailingNeoDarkPreview() {
    ViewerThemedPreview(true, EnclaveThemeId.NeoBrutalist, checksFailingState)
}

@PreviewTest
@Preview(name = "PR Viewer Merge Blocked Tonal Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerMergeBlockedTonalLightPreview() {
    ViewerThemedPreview(false, EnclaveThemeId.Tonal, mergeBlockedState)
}

@PreviewTest
@Preview(name = "PR Viewer Merge Blocked Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 1400)
@Composable
fun GitHubPrViewerMergeBlockedTonalDarkPreview() {
    ViewerThemedPreview(true, EnclaveThemeId.Tonal, mergeBlockedState)
}

@PreviewTest
@Preview(name = "PR Viewer Merge Blocked Neo Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerMergeBlockedNeoLightPreview() {
    ViewerThemedPreview(false, EnclaveThemeId.NeoBrutalist, mergeBlockedState)
}

@PreviewTest
@Preview(name = "PR Viewer Merge Blocked Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 1400)
@Composable
fun GitHubPrViewerMergeBlockedNeoDarkPreview() {
    ViewerThemedPreview(true, EnclaveThemeId.NeoBrutalist, mergeBlockedState)
}

@PreviewTest
@Preview(name = "PR Viewer Merge Ready Tonal Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerMergeReadyTonalLightPreview() {
    ViewerThemedPreview(false, EnclaveThemeId.Tonal, mergeReadyState)
}

@PreviewTest
@Preview(name = "PR Viewer Merge Ready Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 1400)
@Composable
fun GitHubPrViewerMergeReadyTonalDarkPreview() {
    ViewerThemedPreview(true, EnclaveThemeId.Tonal, mergeReadyState)
}

@PreviewTest
@Preview(name = "PR Viewer Merge Ready Neo Light", showBackground = true, heightDp = 1400)
@Composable
fun GitHubPrViewerMergeReadyNeoLightPreview() {
    ViewerThemedPreview(false, EnclaveThemeId.NeoBrutalist, mergeReadyState)
}

@PreviewTest
@Preview(name = "PR Viewer Merge Ready Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 1400)
@Composable
fun GitHubPrViewerMergeReadyNeoDarkPreview() {
    ViewerThemedPreview(true, EnclaveThemeId.NeoBrutalist, mergeReadyState)
}

@PreviewTest
@Preview(name = "PR Viewer Empty Tonal Light", showBackground = true, heightDp = 400)
@Composable
fun GitHubPrViewerEmptyTonalLightPreview() {
    ViewerThemedPreview(false, EnclaveThemeId.Tonal, emptyState)
}

@PreviewTest
@Preview(name = "PR Viewer Empty Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 400)
@Composable
fun GitHubPrViewerEmptyTonalDarkPreview() {
    ViewerThemedPreview(true, EnclaveThemeId.Tonal, emptyState)
}

@PreviewTest
@Preview(name = "PR Viewer Empty Neo Light", showBackground = true, heightDp = 400)
@Composable
fun GitHubPrViewerEmptyNeoLightPreview() {
    ViewerThemedPreview(false, EnclaveThemeId.NeoBrutalist, emptyState)
}

@PreviewTest
@Preview(name = "PR Viewer Empty Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 400)
@Composable
fun GitHubPrViewerEmptyNeoDarkPreview() {
    ViewerThemedPreview(true, EnclaveThemeId.NeoBrutalist, emptyState)
}
