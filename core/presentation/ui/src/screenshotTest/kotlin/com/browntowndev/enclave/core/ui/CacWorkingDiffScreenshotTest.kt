package com.browntowndev.enclave.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.testing.CacWorkingDiffFixtures
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffActions
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffCopy
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffLoadUi
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffScreen
import com.browntowndev.enclave.core.ui.cac.GitHubPrDiffCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileListCopy
import com.browntowndev.enclave.core.ui.cac.GitHubPrFileStatusUi
import com.browntowndev.enclave.core.ui.cac.toLoadUi
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

private val workingDiffCopy =
    CacWorkingDiffCopy(
        title = "Working diff",
        loading = "Loading working diff",
        clean = "No uncommitted changes",
        truncated = "This working diff is truncated",
        baseLine = { sha -> "Base $sha" },
        files =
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
            ),
        diffs =
            GitHubPrDiffCopy(
                title = "Diff",
                loading = "Loading diff",
                empty = "No diff to show",
                expandAction = "Show diff",
                collapseAction = "Hide diff",
                truncated = "This diff is truncated",
            ),
    )

@Composable
private fun WorkingDiffPreview(state: CacWorkingDiffLoadUi) {
    CacWorkingDiffScreen(
        state = state,
        copy = workingDiffCopy,
        actions = CacWorkingDiffActions(),
        onBackClick = {},
    )
}

@PreviewTest
@Preview(name = "Working Diff Ready Tonal Light", showBackground = true, heightDp = 900)
@Composable
fun CacWorkingDiffReadyTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        WorkingDiffPreview(
            CacWorkingDiffFixtures.dirtyDiff.toLoadUi(
                expandedPaths = CacWorkingDiffFixtures.dirtyDiff.files.map { it.path }.toSet(),
            ),
        )
    }
}

@PreviewTest
@Preview(name = "Working Diff Ready Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 900)
@Composable
fun CacWorkingDiffReadyTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        WorkingDiffPreview(
            CacWorkingDiffFixtures.dirtyDiff.toLoadUi(
                expandedPaths = CacWorkingDiffFixtures.dirtyDiff.files.map { it.path }.toSet(),
            ),
        )
    }
}

@PreviewTest
@Preview(name = "Working Diff Ready Neo Light", showBackground = true, heightDp = 900)
@Composable
fun CacWorkingDiffReadyNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        WorkingDiffPreview(
            CacWorkingDiffFixtures.dirtyDiff.toLoadUi(
                expandedPaths = CacWorkingDiffFixtures.dirtyDiff.files.map { it.path }.toSet(),
            ),
        )
    }
}

@PreviewTest
@Preview(name = "Working Diff Ready Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 900)
@Composable
fun CacWorkingDiffReadyNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        WorkingDiffPreview(
            CacWorkingDiffFixtures.dirtyDiff.toLoadUi(
                expandedPaths = CacWorkingDiffFixtures.dirtyDiff.files.map { it.path }.toSet(),
            ),
        )
    }
}

@PreviewTest
@Preview(name = "Working Diff Clean Tonal Light", showBackground = true, heightDp = 400)
@Composable
fun CacWorkingDiffCleanTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        WorkingDiffPreview(CacWorkingDiffFixtures.cleanDiff.toLoadUi())
    }
}

@PreviewTest
@Preview(name = "Working Diff Clean Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 400)
@Composable
fun CacWorkingDiffCleanTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        WorkingDiffPreview(CacWorkingDiffFixtures.cleanDiff.toLoadUi())
    }
}

@PreviewTest
@Preview(name = "Working Diff Clean Neo Light", showBackground = true, heightDp = 400)
@Composable
fun CacWorkingDiffCleanNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        WorkingDiffPreview(CacWorkingDiffFixtures.cleanDiff.toLoadUi())
    }
}

@PreviewTest
@Preview(name = "Working Diff Clean Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 400)
@Composable
fun CacWorkingDiffCleanNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        WorkingDiffPreview(CacWorkingDiffFixtures.cleanDiff.toLoadUi())
    }
}

@PreviewTest
@Preview(name = "Working Diff Truncated Tonal Light", showBackground = true, heightDp = 700)
@Composable
fun CacWorkingDiffTruncatedTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        WorkingDiffPreview(CacWorkingDiffFixtures.truncatedDiff.toLoadUi(expandedPaths = setOf("README.md")))
    }
}

@PreviewTest
@Preview(name = "Working Diff Truncated Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 700)
@Composable
fun CacWorkingDiffTruncatedTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        WorkingDiffPreview(CacWorkingDiffFixtures.truncatedDiff.toLoadUi(expandedPaths = setOf("README.md")))
    }
}

@PreviewTest
@Preview(name = "Working Diff Truncated Neo Light", showBackground = true, heightDp = 700)
@Composable
fun CacWorkingDiffTruncatedNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        WorkingDiffPreview(CacWorkingDiffFixtures.truncatedDiff.toLoadUi(expandedPaths = setOf("README.md")))
    }
}

@PreviewTest
@Preview(name = "Working Diff Truncated Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 700)
@Composable
fun CacWorkingDiffTruncatedNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        WorkingDiffPreview(CacWorkingDiffFixtures.truncatedDiff.toLoadUi(expandedPaths = setOf("README.md")))
    }
}

@PreviewTest
@Preview(name = "Working Diff Error Tonal Light", showBackground = true, heightDp = 400)
@Composable
fun CacWorkingDiffErrorTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        WorkingDiffPreview(CacWorkingDiffLoadUi.Failed("Could not load the working diff"))
    }
}

@PreviewTest
@Preview(name = "Working Diff Error Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 400)
@Composable
fun CacWorkingDiffErrorTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        WorkingDiffPreview(CacWorkingDiffLoadUi.Failed("Could not load the working diff"))
    }
}

@PreviewTest
@Preview(name = "Working Diff Error Neo Light", showBackground = true, heightDp = 400)
@Composable
fun CacWorkingDiffErrorNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        WorkingDiffPreview(CacWorkingDiffLoadUi.Failed("Could not load the working diff"))
    }
}

@PreviewTest
@Preview(name = "Working Diff Error Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 400)
@Composable
fun CacWorkingDiffErrorNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        WorkingDiffPreview(CacWorkingDiffLoadUi.Failed("Could not load the working diff"))
    }
}
