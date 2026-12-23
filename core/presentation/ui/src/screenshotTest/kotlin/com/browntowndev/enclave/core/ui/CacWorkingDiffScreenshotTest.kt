package com.browntowndev.enclave.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.testing.CacWorkingDiffFixtures
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffActions
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffCopy
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffLoadUi
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffScreen
import com.browntowndev.enclave.core.ui.cac.toLoadUi

private val workingDiffCopy =
    CacWorkingDiffCopy(
        title = "Working diff",
        loading = "Loading working diff",
        clean = "No uncommitted changes",
        truncated = "This working diff is truncated",
        baseLine = { sha -> "Base $sha" },
        files = gitHubPrFileListCopy,
        diffs = gitHubPrDiffCopy,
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

@Composable
private fun WorkingDiffThemedPreview(
    darkTheme: Boolean,
    state: CacWorkingDiffLoadUi,
) {
    ThemedSample(darkTheme = darkTheme) {
        WorkingDiffPreview(state)
    }
}

private val readyState =
    CacWorkingDiffFixtures.dirtyDiff.toLoadUi(
        expandedPaths = CacWorkingDiffFixtures.dirtyDiff.files.map { it.path }.toSet(),
    )

private val cleanState = CacWorkingDiffFixtures.cleanDiff.toLoadUi()

private val truncatedState =
    CacWorkingDiffFixtures.truncatedDiff.toLoadUi(expandedPaths = setOf("README.md"))

private val errorState = CacWorkingDiffLoadUi.Failed("Could not load the working diff")

@PreviewTest
@Preview(name = "Working Diff Ready Tonal Light", showBackground = true, heightDp = 900)
@Composable
fun CacWorkingDiffReadyTonalLightPreview() {
    WorkingDiffThemedPreview(false, readyState)
}

@PreviewTest
@Preview(name = "Working Diff Ready Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 900)
@Composable
fun CacWorkingDiffReadyTonalDarkPreview() {
    WorkingDiffThemedPreview(true, readyState)
}

@PreviewTest
@Preview(name = "Working Diff Clean Tonal Light", showBackground = true, heightDp = 400)
@Composable
fun CacWorkingDiffCleanTonalLightPreview() {
    WorkingDiffThemedPreview(false, cleanState)
}

@PreviewTest
@Preview(name = "Working Diff Clean Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 400)
@Composable
fun CacWorkingDiffCleanTonalDarkPreview() {
    WorkingDiffThemedPreview(true, cleanState)
}

@PreviewTest
@Preview(name = "Working Diff Truncated Tonal Light", showBackground = true, heightDp = 700)
@Composable
fun CacWorkingDiffTruncatedTonalLightPreview() {
    WorkingDiffThemedPreview(false, truncatedState)
}

@PreviewTest
@Preview(name = "Working Diff Truncated Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 700)
@Composable
fun CacWorkingDiffTruncatedTonalDarkPreview() {
    WorkingDiffThemedPreview(true, truncatedState)
}

@PreviewTest
@Preview(name = "Working Diff Error Tonal Light", showBackground = true, heightDp = 400)
@Composable
fun CacWorkingDiffErrorTonalLightPreview() {
    WorkingDiffThemedPreview(false, errorState)
}

@PreviewTest
@Preview(name = "Working Diff Error Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 400)
@Composable
fun CacWorkingDiffErrorTonalDarkPreview() {
    WorkingDiffThemedPreview(true, errorState)
}

