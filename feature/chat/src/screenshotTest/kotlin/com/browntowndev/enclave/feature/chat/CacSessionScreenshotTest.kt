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
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacBannerRunningSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerRunning Tonal Dark", showBackground = true)
@Composable
fun CacBannerRunningTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacBannerRunningSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerComplete Tonal Light", showBackground = true)
@Composable
fun CacBannerCompleteTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacBannerCompleteSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerComplete Tonal Dark", showBackground = true)
@Composable
fun CacBannerCompleteTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacBannerCompleteSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserBrowse Tonal Light", showBackground = true)
@Composable
fun CacChooserBrowseTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserBrowseSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserBrowse Tonal Dark", showBackground = true)
@Composable
fun CacChooserBrowseTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserBrowseSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserBrowsePickerUnavailable Tonal Light", showBackground = true)
@Composable
fun CacChooserBrowsePickerUnavailableTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserBrowsePickerUnavailableSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserBrowsePickerUnavailable Tonal Dark", showBackground = true)
@Composable
fun CacChooserBrowsePickerUnavailableTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserBrowsePickerUnavailableSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserPicker Tonal Light", showBackground = true)
@Composable
fun CacChooserPickerTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserPickerSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserPicker Tonal Dark", showBackground = true)
@Composable
fun CacChooserPickerTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserPickerSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserPickerSelected Tonal Light", showBackground = true)
@Composable
fun CacChooserPickerSelectedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserPickerSelectedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserPickerSelected Tonal Dark", showBackground = true)
@Composable
fun CacChooserPickerSelectedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserPickerSelectedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserJustAdded Tonal Light", showBackground = true)
@Composable
fun CacChooserJustAddedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserJustAddedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserJustAdded Tonal Dark", showBackground = true)
@Composable
fun CacChooserJustAddedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserJustAddedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserConnect Tonal Light", showBackground = true)
@Composable
fun CacChooserConnectTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserConnectSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserConnect Tonal Dark", showBackground = true)
@Composable
fun CacChooserConnectTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserConnectSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEnvLoadFailed Tonal Light", showBackground = true)
@Composable
fun CacChooserEnvLoadFailedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserEnvLoadFailedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEnvLoadFailed Tonal Dark", showBackground = true)
@Composable
fun CacChooserEnvLoadFailedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserEnvLoadFailedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEnvLoadFailedNoDefault Tonal Light", showBackground = true)
@Composable
fun CacChooserEnvLoadFailedNoDefaultTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserEnvLoadFailedNoDefaultSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEnvLoadFailedNoDefault Tonal Dark", showBackground = true)
@Composable
fun CacChooserEnvLoadFailedNoDefaultTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserEnvLoadFailedNoDefaultSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEmptyEnvironments Tonal Light", showBackground = true)
@Composable
fun CacChooserEmptyEnvironmentsTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserEmptyEnvironmentsSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserEmptyEnvironments Tonal Dark", showBackground = true)
@Composable
fun CacChooserEmptyEnvironmentsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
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

// ENC-1360: Browse step with the GitHub picker unavailable still offers a
// startable saved environment (Start enabled); the picker gates only the
// new-environment step.
@Composable
private fun CacChooserBrowsePickerUnavailableSample() {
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
