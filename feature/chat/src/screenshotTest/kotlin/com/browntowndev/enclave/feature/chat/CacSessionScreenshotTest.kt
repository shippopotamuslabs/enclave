package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.feature.chat.components.CacSessionBanner
import com.browntowndev.enclave.feature.chat.components.CacSessionChooserContent

/**
 * ENC-384 goldens for the CAC remote-session banner and chooser.
 * The chooser is staged via EnclaveStagedSheet (live sheets record blank
 * in the preview harness, ENC-443); banner renders live.
 */
@PreviewTest
@Preview(name = "CacBannerRunning Tonal Light", showBackground = true)
@Composable
fun CacBannerRunningTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacBannerRunningSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerRunning Tonal Dark", showBackground = true)
@Composable
fun CacBannerRunningTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacBannerRunningSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerRunning Neo Light", showBackground = true)
@Composable
fun CacBannerRunningNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacBannerRunningSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerRunning Neo Dark", showBackground = true)
@Composable
fun CacBannerRunningNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacBannerRunningSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerComplete Tonal Light", showBackground = true)
@Composable
fun CacBannerCompleteTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacBannerCompleteSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerComplete Tonal Dark", showBackground = true)
@Composable
fun CacBannerCompleteTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacBannerCompleteSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerComplete Neo Light", showBackground = true)
@Composable
fun CacBannerCompleteNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacBannerCompleteSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerComplete Neo Dark", showBackground = true)
@Composable
fun CacBannerCompleteNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacBannerCompleteSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserBrowse Tonal Light", showBackground = true)
@Composable
fun CacChooserBrowseTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserBrowseSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserBrowse Tonal Dark", showBackground = true)
@Composable
fun CacChooserBrowseTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserBrowseSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserBrowse Neo Light", showBackground = true)
@Composable
fun CacChooserBrowseNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserBrowseSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserBrowse Neo Dark", showBackground = true)
@Composable
fun CacChooserBrowseNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserBrowseSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserPicker Tonal Light", showBackground = true)
@Composable
fun CacChooserPickerTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserPickerSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserPicker Tonal Dark", showBackground = true)
@Composable
fun CacChooserPickerTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserPickerSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserPicker Neo Light", showBackground = true)
@Composable
fun CacChooserPickerNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserPickerSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserPicker Neo Dark", showBackground = true)
@Composable
fun CacChooserPickerNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserPickerSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserPickerSelected Tonal Light", showBackground = true)
@Composable
fun CacChooserPickerSelectedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserPickerSelectedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserPickerSelected Tonal Dark", showBackground = true)
@Composable
fun CacChooserPickerSelectedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserPickerSelectedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserPickerSelected Neo Light", showBackground = true)
@Composable
fun CacChooserPickerSelectedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserPickerSelectedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserPickerSelected Neo Dark", showBackground = true)
@Composable
fun CacChooserPickerSelectedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserPickerSelectedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserJustAdded Tonal Light", showBackground = true)
@Composable
fun CacChooserJustAddedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserJustAddedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserJustAdded Tonal Dark", showBackground = true)
@Composable
fun CacChooserJustAddedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserJustAddedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserJustAdded Neo Light", showBackground = true)
@Composable
fun CacChooserJustAddedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserJustAddedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserJustAdded Neo Dark", showBackground = true)
@Composable
fun CacChooserJustAddedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserJustAddedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserConnect Tonal Light", showBackground = true)
@Composable
fun CacChooserConnectTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserConnectSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserConnect Tonal Dark", showBackground = true)
@Composable
fun CacChooserConnectTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserConnectSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserConnect Neo Light", showBackground = true)
@Composable
fun CacChooserConnectNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserConnectSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserConnect Neo Dark", showBackground = true)
@Composable
fun CacChooserConnectNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserConnectSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEnvLoadFailed Tonal Light", showBackground = true)
@Composable
fun CacChooserEnvLoadFailedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserEnvLoadFailedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEnvLoadFailed Tonal Dark", showBackground = true)
@Composable
fun CacChooserEnvLoadFailedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserEnvLoadFailedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEnvLoadFailed Neo Light", showBackground = true)
@Composable
fun CacChooserEnvLoadFailedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserEnvLoadFailedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEnvLoadFailed Neo Dark", showBackground = true)
@Composable
fun CacChooserEnvLoadFailedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserEnvLoadFailedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEnvLoadFailedNoDefault Tonal Light", showBackground = true)
@Composable
fun CacChooserEnvLoadFailedNoDefaultTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserEnvLoadFailedNoDefaultSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEnvLoadFailedNoDefault Tonal Dark", showBackground = true)
@Composable
fun CacChooserEnvLoadFailedNoDefaultTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserEnvLoadFailedNoDefaultSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEnvLoadFailedNoDefault Neo Light", showBackground = true)
@Composable
fun CacChooserEnvLoadFailedNoDefaultNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserEnvLoadFailedNoDefaultSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEnvLoadFailedNoDefault Neo Dark", showBackground = true)
@Composable
fun CacChooserEnvLoadFailedNoDefaultNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserEnvLoadFailedNoDefaultSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEmptyEnvironments Tonal Light", showBackground = true)
@Composable
fun CacChooserEmptyEnvironmentsTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserEmptyEnvironmentsSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEmptyEnvironments Tonal Dark", showBackground = true)
@Composable
fun CacChooserEmptyEnvironmentsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserEmptyEnvironmentsSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEmptyEnvironments Neo Light", showBackground = true)
@Composable
fun CacChooserEmptyEnvironmentsNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserEmptyEnvironmentsSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEmptyEnvironments Neo Dark", showBackground = true)
@Composable
fun CacChooserEmptyEnvironmentsNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserEmptyEnvironmentsSample() }
    }
}

@Composable
private fun CacBannerRunningSample() {
    Column(modifier = Modifier.width(400.dp)) {
        CacSessionBanner(
            banner =
                CacSessionBannerUi(
                    phase = CacSessionPhaseUi.RUNNING,
                    environment = "stratum",
                    project = "cac-live-test",
                ),
            onStopClick = {},
            onDismiss = {},
        )
    }
}

@Composable
private fun CacBannerCompleteSample() {
    Column(modifier = Modifier.width(400.dp)) {
        CacSessionBanner(
            banner =
                CacSessionBannerUi(
                    phase = CacSessionPhaseUi.COMPLETE,
                    environment = "stratum",
                    project = "cac-live-test",
                ),
            onStopClick = {},
            onDismiss = {},
        )
    }
}

@Composable
private fun CacChooserBrowseSample() {
    EnclaveStagedSheet {
        CacSessionChooserContent(
            chooser =
                CacSessionChooserUiState(
                    environments =
                        listOf(
                            WorkbenchEnvironmentRowUi(
                                name = "enclave",
                                repoSlug = "shippopotamuslabs/enclave",
                                status = CacEnvironmentReviewStatusUi.Published,
                                version = 3,
                                checkpointRef = "ckpt-9f2ab41cd7",
                            ),
                            WorkbenchEnvironmentRowUi(
                                name = "stratum",
                                repoSlug = "shippopotamuslabs/stratum",
                                status = CacEnvironmentReviewStatusUi.Published,
                                version = 1,
                            ),
                            WorkbenchEnvironmentRowUi(name = "default"),
                        ),
                    selectedEnvironment = "enclave",
                    project = "shippopotamuslabs/enclave",
                    repoPicker =
                        GitHubRepoPickerUiState.Ready(
                            listOf("shippopotamuslabs/enclave", "shippopotamuslabs/stratum"),
                        ),
                ),
            onEnvironmentSelected = {},
            onStartClick = {},
        )
    }
}

@Composable
private fun CacChooserPickerSample() {
    EnclaveStagedSheet {
        CacSessionChooserContent(
            chooser =
                CacSessionChooserUiState(
                    environments =
                        listOf(
                            WorkbenchEnvironmentRowUi(
                                name = "enclave",
                                repoSlug = "shippopotamuslabs/enclave",
                                status = CacEnvironmentReviewStatusUi.Published,
                                version = 3,
                                checkpointRef = "ckpt-9f2ab41cd7",
                            ),
                            WorkbenchEnvironmentRowUi(name = "default"),
                        ),
                    selectedEnvironment = "enclave",
                    project = "",
                    repoPicker =
                        GitHubRepoPickerUiState.Ready(
                            listOf(
                                "shippopotamuslabs/enclave",
                                "shippopotamuslabs/stratum",
                                "octocat/new-thing",
                            ),
                        ),
                    step = CacChooserStepUi.RepoPicker(),
                ),
            onEnvironmentSelected = {},
            onStartClick = {},
        )
    }
}

@Composable
private fun CacChooserPickerSelectedSample() {
    EnclaveStagedSheet {
        CacSessionChooserContent(
            chooser =
                CacSessionChooserUiState(
                    environments =
                        listOf(
                            WorkbenchEnvironmentRowUi(
                                name = "enclave",
                                repoSlug = "shippopotamuslabs/enclave",
                                status = CacEnvironmentReviewStatusUi.Published,
                                version = 3,
                                checkpointRef = "ckpt-9f2ab41cd7",
                            ),
                            WorkbenchEnvironmentRowUi(name = "default"),
                        ),
                    selectedEnvironment = "enclave",
                    project = "octocat/new-thing",
                    repoPicker =
                        GitHubRepoPickerUiState.Ready(
                            listOf(
                                "shippopotamuslabs/enclave",
                                "shippopotamuslabs/stratum",
                                "octocat/new-thing",
                            ),
                        ),
                    step = CacChooserStepUi.RepoPicker(),
                ),
            onEnvironmentSelected = {},
            onStartClick = {},
        )
    }
}

@Composable
private fun CacChooserJustAddedSample() {
    EnclaveStagedSheet {
        CacSessionChooserContent(
            chooser =
                CacSessionChooserUiState(
                    environments =
                        listOf(
                            WorkbenchEnvironmentRowUi(
                                name = "enclave",
                                repoSlug = "shippopotamuslabs/enclave",
                                status = CacEnvironmentReviewStatusUi.Published,
                                version = 3,
                                checkpointRef = "ckpt-9f2ab41cd7",
                            ),
                            WorkbenchEnvironmentRowUi(
                                name = "octocat-new-thing",
                                repoSlug = "octocat/new-thing",
                                status = CacEnvironmentReviewStatusUi.Draft,
                            ),
                            WorkbenchEnvironmentRowUi(name = "default"),
                        ),
                    selectedEnvironment = "octocat-new-thing",
                    project = "octocat/new-thing",
                    repoPicker =
                        GitHubRepoPickerUiState.Ready(
                            listOf("shippopotamuslabs/enclave", "octocat/new-thing"),
                        ),
                    justAddedEnvironment = "octocat-new-thing",
                ),
            onEnvironmentSelected = {},
            onStartClick = {},
        )
    }
}

@Composable
private fun CacChooserEnvLoadFailedSample() {
    EnclaveStagedSheet {
        CacSessionChooserContent(
            chooser =
                CacSessionChooserUiState(
                    environments = listOf(WorkbenchEnvironmentRowUi(name = "enclave")),
                    selectedEnvironment = "enclave",
                    project = "shippopotamuslabs/enclave",
                    envLoadFailed = true,
                    repoPicker =
                        GitHubRepoPickerUiState.Ready(
                            listOf("shippopotamuslabs/enclave", "shippopotamuslabs/stratum"),
                        ),
                ),
            onEnvironmentSelected = {},
            onStartClick = {},
        )
    }
}

@Composable
private fun CacChooserEnvLoadFailedNoDefaultSample() {
    EnclaveStagedSheet {
        CacSessionChooserContent(
            chooser =
                CacSessionChooserUiState(
                    environments = emptyList(),
                    selectedEnvironment = "",
                    project = "",
                    envLoadFailed = true,
                    repoPicker =
                        GitHubRepoPickerUiState.Ready(
                            listOf("shippopotamuslabs/enclave", "shippopotamuslabs/stratum"),
                        ),
                ),
            onEnvironmentSelected = {},
            onStartClick = {},
        )
    }
}

@Composable
private fun CacChooserEmptyEnvironmentsSample() {
    EnclaveStagedSheet {
        CacSessionChooserContent(
            chooser =
                CacSessionChooserUiState(
                    environments = emptyList(),
                    selectedEnvironment = "",
                    project = "",
                    repoPicker =
                        GitHubRepoPickerUiState.Ready(
                            listOf("shippopotamuslabs/enclave", "shippopotamuslabs/stratum"),
                        ),
                ),
            onEnvironmentSelected = {},
            onStartClick = {},
        )
    }
}

@Composable
private fun CacChooserConnectSample() {
    EnclaveStagedSheet {
        CacSessionChooserContent(
            chooser =
                CacSessionChooserUiState(
                    environments =
                        listOf(
                            WorkbenchEnvironmentRowUi(
                                name = "enclave",
                                repoSlug = "shippopotamuslabs/enclave",
                                status = CacEnvironmentReviewStatusUi.Published,
                                version = 3,
                                checkpointRef = "ckpt-9f2ab41cd7",
                            ),
                            WorkbenchEnvironmentRowUi(name = "default"),
                        ),
                    selectedEnvironment = "enclave",
                    project = "shippopotamuslabs/enclave",
                    repoPicker = GitHubRepoPickerUiState.Disconnected(),
                    step = CacChooserStepUi.RepoPicker(),
                ),
            onEnvironmentSelected = {},
            onStartClick = {},
        )
    }
}
