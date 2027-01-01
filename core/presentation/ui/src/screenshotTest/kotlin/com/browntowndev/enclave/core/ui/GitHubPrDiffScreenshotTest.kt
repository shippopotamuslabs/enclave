package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileDiffList
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileDiffListActions
import com.browntowndev.enclave.core.ui.cac.GitHubPrLoadUi
import com.browntowndev.enclave.core.ui.cac.toViewerUi
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail

@Composable
private fun DiffStates() {
    val detail =
        GitHubSessionPullRequestDetail(
            pullRequest = GitHubPrFixtures.mergeReadyPullRequest,
            diffs = GitHubPrFixtures.mergeReadyDiffs,
            checksAndReview = GitHubPrFixtures.passingChecksAndReview,
        )
    val collapsed = detail.toViewerUi().rows
    val expanded = detail.toViewerUi(expandedPaths = GitHubPrFixtures.mergeReadyDiffs.map { it.path }.toSet()).rows
    Column(
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        GitHubPrFileDiffList(GitHubPrLoadUi.Ready(collapsed), gitHubPrFileDiffListCopy, GitHubPrFileDiffListActions())
        GitHubPrFileDiffList(GitHubPrLoadUi.Ready(expanded), gitHubPrFileDiffListCopy, GitHubPrFileDiffListActions())
        GitHubPrFileDiffList(GitHubPrLoadUi.Loading, gitHubPrFileDiffListCopy, GitHubPrFileDiffListActions())
        GitHubPrFileDiffList(GitHubPrLoadUi.Empty, gitHubPrFileDiffListCopy, GitHubPrFileDiffListActions())
        GitHubPrFileDiffList(
            GitHubPrLoadUi.Failed("Could not load the diff"),
            gitHubPrFileDiffListCopy,
            GitHubPrFileDiffListActions(),
        )
    }
}

@PreviewTest
@Preview(name = "PR Diff Tonal Light", showBackground = true, heightDp = 1100)
@Composable
fun GitHubPrDiffTonalLightPreview() {
    ThemedSample(darkTheme = false) { DiffStates() }
}

@PreviewTest
@Preview(name = "PR Diff Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 1100)
@Composable
fun GitHubPrDiffTonalDarkPreview() {
    ThemedSample(darkTheme = true) { DiffStates() }
}
