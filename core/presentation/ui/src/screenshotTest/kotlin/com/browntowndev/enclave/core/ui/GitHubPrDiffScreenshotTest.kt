package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.core.ui.cac.GitHubPrDiffActions
import com.browntowndev.enclave.core.ui.cac.GitHubPrDiffCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrDiffViewer
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileList
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileListActions
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileListCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileStatusUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrLoadUi
import com.browntowndev.enclave.core.ui.cac.toUi
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

internal val gitHubPrFileListCopy =
    GitHubPrFileListCopy(
        title = "Files",
        loading = "Loading files",
        empty = "No files changed",
        statusLabel = { status ->
            when (status) {
                GitHubPrFileStatusUi.Added -> "Added"
                GitHubPrFileStatusUi.Removed -> "Removed"
                GitHubPrFileStatusUi.Modified -> "Modified"
                GitHubPrFileStatusUi.Renamed -> "Renamed"
                GitHubPrFileStatusUi.Copied -> "Copied"
                GitHubPrFileStatusUi.Changed -> "Changed"
                GitHubPrFileStatusUi.Unchanged -> "Unchanged"
            }
        },
        countsLine = { additions, deletions -> "+$additions -$deletions" },
        renamedLine = { previous -> "Renamed from $previous" },
    )

internal val gitHubPrDiffCopy =
    GitHubPrDiffCopy(
        title = "Diff",
        loading = "Loading diff",
        empty = "No diff to show",
        expandAction = "Show diff",
        collapseAction = "Hide diff",
        truncated = "This diff is truncated",
    )

@Composable
private fun FileListStates() {
    val files = GitHubPrFixtures.mergeReadyPullRequest.files.map { it.toUi() }
    Column(
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        GitHubPrFileList(GitHubPrLoadUi.Ready(files), gitHubPrFileListCopy, GitHubPrFileListActions())
        GitHubPrFileList(GitHubPrLoadUi.Loading, gitHubPrFileListCopy, GitHubPrFileListActions())
        GitHubPrFileList(GitHubPrLoadUi.Empty, gitHubPrFileListCopy, GitHubPrFileListActions())
        GitHubPrFileList(
            GitHubPrLoadUi.Failed("Could not load files"),
            gitHubPrFileListCopy,
            GitHubPrFileListActions(),
        )
    }
}

@Composable
private fun DiffStates() {
    val collapsed = GitHubPrFixtures.mergeReadyDiffs.map { it.toUi() }
    val expanded = GitHubPrFixtures.mergeReadyDiffs.map { it.toUi().copy(expanded = true) }
    Column(
        modifier = Modifier.padding(ShippopotamusSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        GitHubPrDiffViewer(GitHubPrLoadUi.Ready(collapsed), gitHubPrDiffCopy, GitHubPrDiffActions())
        GitHubPrDiffViewer(GitHubPrLoadUi.Ready(expanded), gitHubPrDiffCopy, GitHubPrDiffActions())
        GitHubPrDiffViewer(GitHubPrLoadUi.Loading, gitHubPrDiffCopy, GitHubPrDiffActions())
        GitHubPrDiffViewer(GitHubPrLoadUi.Empty, gitHubPrDiffCopy, GitHubPrDiffActions())
        GitHubPrDiffViewer(GitHubPrLoadUi.Failed("Could not load the diff"), gitHubPrDiffCopy, GitHubPrDiffActions())
    }
}

@PreviewTest
@Preview(name = "PR Files Tonal Light", showBackground = true, heightDp = 800)
@Composable
fun GitHubPrFilesTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { FileListStates() }
}

@PreviewTest
@Preview(name = "PR Files Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 800)
@Composable
fun GitHubPrFilesTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { FileListStates() }
}

@PreviewTest
@Preview(name = "PR Files Neo Light", showBackground = true, heightDp = 800)
@Composable
fun GitHubPrFilesNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { FileListStates() }
}

@PreviewTest
@Preview(name = "PR Files Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 800)
@Composable
fun GitHubPrFilesNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { FileListStates() }
}

@PreviewTest
@Preview(name = "PR Diff Tonal Light", showBackground = true, heightDp = 1100)
@Composable
fun GitHubPrDiffTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { DiffStates() }
}

@PreviewTest
@Preview(name = "PR Diff Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 1100)
@Composable
fun GitHubPrDiffTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { DiffStates() }
}

@PreviewTest
@Preview(name = "PR Diff Neo Light", showBackground = true, heightDp = 1100)
@Composable
fun GitHubPrDiffNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { DiffStates() }
}

@PreviewTest
@Preview(name = "PR Diff Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 1100)
@Composable
fun GitHubPrDiffNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { DiffStates() }
}
