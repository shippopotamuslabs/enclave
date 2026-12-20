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
@Preview(name = "CacChooserRepo Tonal Light", showBackground = true)
@Composable
fun CacChooserRepoTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserRepoSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserRepo Tonal Dark", showBackground = true)
@Composable
fun CacChooserRepoTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserRepoSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserRepo Neo Light", showBackground = true)
@Composable
fun CacChooserRepoNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserRepoSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserRepo Neo Dark", showBackground = true)
@Composable
fun CacChooserRepoNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserRepoSample() }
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
            onProjectChange = {},
            onStartClick = {},
        )
    }
}

@Composable
private fun CacChooserRepoSample() {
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
                    repoPicker =
                        GitHubRepoPickerUiState.Ready(
                            listOf("shippopotamuslabs/enclave", "shippopotamuslabs/stratum"),
                        ),
                    isRepoSectionExpanded = true,
                ),
            onEnvironmentSelected = {},
            onProjectChange = {},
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
                    isRepoSectionExpanded = true,
                ),
            onEnvironmentSelected = {},
            onProjectChange = {},
            onStartClick = {},
        )
    }
}
