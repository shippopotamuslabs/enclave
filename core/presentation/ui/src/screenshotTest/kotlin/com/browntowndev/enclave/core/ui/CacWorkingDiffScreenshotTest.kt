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
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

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
    themeFamily: EnclaveThemeId,
    state: CacWorkingDiffLoadUi,
) {
    ThemedSample(darkTheme = darkTheme, themeFamily = themeFamily) {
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
    WorkingDiffThemedPreview(false, EnclaveThemeId.Tonal, readyState)
}

@PreviewTest
@Preview(name = "Working Diff Ready Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 900)
@Composable
fun CacWorkingDiffReadyTonalDarkPreview() {
    WorkingDiffThemedPreview(true, EnclaveThemeId.Tonal, readyState)
}

@PreviewTest
@Preview(name = "Working Diff Ready Neo Light", showBackground = true, heightDp = 900)
@Composable
fun CacWorkingDiffReadyNeoLightPreview() {
    WorkingDiffThemedPreview(false, EnclaveThemeId.NeoBrutalist, readyState)
}

@PreviewTest
@Preview(name = "Working Diff Ready Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 900)
@Composable
fun CacWorkingDiffReadyNeoDarkPreview() {
    WorkingDiffThemedPreview(true, EnclaveThemeId.NeoBrutalist, readyState)
}

@PreviewTest
@Preview(name = "Working Diff Clean Tonal Light", showBackground = true, heightDp = 400)
@Composable
fun CacWorkingDiffCleanTonalLightPreview() {
    WorkingDiffThemedPreview(false, EnclaveThemeId.Tonal, cleanState)
}

@PreviewTest
@Preview(name = "Working Diff Clean Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 400)
@Composable
fun CacWorkingDiffCleanTonalDarkPreview() {
    WorkingDiffThemedPreview(true, EnclaveThemeId.Tonal, cleanState)
}

@PreviewTest
@Preview(name = "Working Diff Clean Neo Light", showBackground = true, heightDp = 400)
@Composable
fun CacWorkingDiffCleanNeoLightPreview() {
    WorkingDiffThemedPreview(false, EnclaveThemeId.NeoBrutalist, cleanState)
}

@PreviewTest
@Preview(name = "Working Diff Clean Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 400)
@Composable
fun CacWorkingDiffCleanNeoDarkPreview() {
    WorkingDiffThemedPreview(true, EnclaveThemeId.NeoBrutalist, cleanState)
}

@PreviewTest
@Preview(name = "Working Diff Truncated Tonal Light", showBackground = true, heightDp = 700)
@Composable
fun CacWorkingDiffTruncatedTonalLightPreview() {
    WorkingDiffThemedPreview(false, EnclaveThemeId.Tonal, truncatedState)
}

@PreviewTest
@Preview(name = "Working Diff Truncated Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 700)
@Composable
fun CacWorkingDiffTruncatedTonalDarkPreview() {
    WorkingDiffThemedPreview(true, EnclaveThemeId.Tonal, truncatedState)
}

@PreviewTest
@Preview(name = "Working Diff Truncated Neo Light", showBackground = true, heightDp = 700)
@Composable
fun CacWorkingDiffTruncatedNeoLightPreview() {
    WorkingDiffThemedPreview(false, EnclaveThemeId.NeoBrutalist, truncatedState)
}

@PreviewTest
@Preview(name = "Working Diff Truncated Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 700)
@Composable
fun CacWorkingDiffTruncatedNeoDarkPreview() {
    WorkingDiffThemedPreview(true, EnclaveThemeId.NeoBrutalist, truncatedState)
}

@PreviewTest
@Preview(name = "Working Diff Error Tonal Light", showBackground = true, heightDp = 400)
@Composable
fun CacWorkingDiffErrorTonalLightPreview() {
    WorkingDiffThemedPreview(false, EnclaveThemeId.Tonal, errorState)
}

@PreviewTest
@Preview(name = "Working Diff Error Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117, heightDp = 400)
@Composable
fun CacWorkingDiffErrorTonalDarkPreview() {
    WorkingDiffThemedPreview(true, EnclaveThemeId.Tonal, errorState)
}

@PreviewTest
@Preview(name = "Working Diff Error Neo Light", showBackground = true, heightDp = 400)
@Composable
fun CacWorkingDiffErrorNeoLightPreview() {
    WorkingDiffThemedPreview(false, EnclaveThemeId.NeoBrutalist, errorState)
}

@PreviewTest
@Preview(name = "Working Diff Error Neo Dark", showBackground = true, backgroundColor = 0xFF141118, heightDp = 400)
@Composable
fun CacWorkingDiffErrorNeoDarkPreview() {
    WorkingDiffThemedPreview(true, EnclaveThemeId.NeoBrutalist, errorState)
}
