package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.core.ui.cac.GitHubPrLoadUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrMergeActions
import com.browntowndev.enclave.core.ui.cac.GitHubPrMergeButton
import com.browntowndev.enclave.core.ui.cac.GitHubPrReviewState
import com.browntowndev.enclave.core.ui.cac.toMergeUi
import com.browntowndev.enclave.core.ui.cac.toUi
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
private fun ReviewStates() {
    Column(
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        GitHubPrReviewState(
            GitHubPrLoadUi.Ready(GitHubPrFixtures.passingChecksAndReview.review.toUi()),
            reviewCopy,
        )
        GitHubPrReviewState(
            GitHubPrLoadUi.Ready(GitHubPrFixtures.failingChecksAndReview.review.toUi()),
            reviewCopy,
        )
        GitHubPrReviewState(GitHubPrLoadUi.Loading, reviewCopy)
        GitHubPrReviewState(GitHubPrLoadUi.Empty, reviewCopy)
        GitHubPrReviewState(GitHubPrLoadUi.Failed("Could not load review"), reviewCopy)
    }
}

@Composable
private fun MergeStates() {
    Column(
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        GitHubPrMergeButton(
            GitHubPrLoadUi.Ready(GitHubPrFixtures.mergeReadyPullRequest.toMergeUi()),
            mergeCopy,
            GitHubPrMergeActions(),
        )
        GitHubPrMergeButton(
            GitHubPrLoadUi.Ready(GitHubPrFixtures.mergeBlockedPullRequest.toMergeUi()),
            mergeCopy,
            GitHubPrMergeActions(),
        )
        GitHubPrMergeButton(GitHubPrLoadUi.Loading, mergeCopy, GitHubPrMergeActions())
        GitHubPrMergeButton(GitHubPrLoadUi.Empty, mergeCopy, GitHubPrMergeActions())
        GitHubPrMergeButton(
            GitHubPrLoadUi.Failed("Could not load merge status"),
            mergeCopy,
            GitHubPrMergeActions(),
        )
    }
}

@PreviewTest
@Preview(name = "PR Review Tonal Light", showBackground = true, heightDp = 800)
@Composable
fun GitHubPrReviewTonalLightPreview() {
    ThemedSample(darkTheme = false) { ReviewStates() }
}

@PreviewTest
@Preview(name = "PR Review Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 800)
@Composable
fun GitHubPrReviewTonalDarkPreview() {
    ThemedSample(darkTheme = true) { ReviewStates() }
}

@PreviewTest
@Preview(name = "PR Merge Tonal Light", showBackground = true, heightDp = 900)
@Composable
fun GitHubPrMergeTonalLightPreview() {
    ThemedSample(darkTheme = false) { MergeStates() }
}

@PreviewTest
@Preview(name = "PR Merge Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 900)
@Composable
fun GitHubPrMergeTonalDarkPreview() {
    ThemedSample(darkTheme = true) { MergeStates() }
}

