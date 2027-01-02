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
import com.browntowndev.enclave.feature.chat.components.CacSessionBannerCallbacks
import com.browntowndev.enclave.feature.chat.components.CacSessionChooserContent
import com.browntowndev.enclave.feature.chat.components.CacStepsSheetContent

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
@Preview(name = "CacBannerStarting Tonal Light", showBackground = true)
@Composable
fun CacBannerStartingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacBannerStartingSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerStarting Tonal Dark", showBackground = true)
@Composable
fun CacBannerStartingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacBannerStartingSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerFailed Tonal Light", showBackground = true)
@Composable
fun CacBannerFailedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacBannerFailedSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerFailed Tonal Dark", showBackground = true)
@Composable
fun CacBannerFailedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacBannerFailedSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerStopped Tonal Light", showBackground = true)
@Composable
fun CacBannerStoppedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacBannerStoppedSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerStopped Tonal Dark", showBackground = true)
@Composable
fun CacBannerStoppedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacBannerStoppedSample() }
    }
}

@PreviewTest
@Preview(name = "CacDockSaving Tonal Light", showBackground = true)
@Composable
fun CacDockSavingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacDockSavingSample() }
    }
}

@PreviewTest
@Preview(name = "CacDockSaving Tonal Dark", showBackground = true)
@Composable
fun CacDockSavingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacDockSavingSample() }
    }
}

@PreviewTest
@Preview(name = "CacDockSaveFailed Tonal Light", showBackground = true)
@Composable
fun CacDockSaveFailedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacDockSaveFailedSample() }
    }
}

@PreviewTest
@Preview(name = "CacDockSaveFailed Tonal Dark", showBackground = true)
@Composable
fun CacDockSaveFailedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacDockSaveFailedSample() }
    }
}

@PreviewTest
@Preview(name = "CacDockSavedBranchDate Tonal Light", showBackground = true)
@Composable
fun CacDockSavedBranchDateTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacDockSavedBranchDateSample() }
    }
}

@PreviewTest
@Preview(name = "CacDockSavedBranchDate Tonal Dark", showBackground = true)
@Composable
fun CacDockSavedBranchDateTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacDockSavedBranchDateSample() }
    }
}

@PreviewTest
@Preview(name = "CacDockSavedDateOnly Tonal Light", showBackground = true)
@Composable
fun CacDockSavedDateOnlyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacDockSavedDateOnlySample() }
    }
}

@PreviewTest
@Preview(name = "CacDockSavedDateOnly Tonal Dark", showBackground = true)
@Composable
fun CacDockSavedDateOnlyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacDockSavedDateOnlySample() }
    }
}

@PreviewTest
@Preview(name = "CacDockSavedLongBranch Tonal Light", showBackground = true)
@Composable
fun CacDockSavedLongBranchTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacDockSavedLongBranchSample() }
    }
}

@PreviewTest
@Preview(name = "CacDockSavedLongBranch Tonal Dark", showBackground = true)
@Composable
fun CacDockSavedLongBranchTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacDockSavedLongBranchSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerLongTruncation Tonal Light", showBackground = true)
@Composable
fun CacBannerLongTruncationTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacBannerLongTruncationSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerLongTruncation Tonal Dark", showBackground = true)
@Composable
fun CacBannerLongTruncationTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacBannerLongTruncationSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerCleanBranch Tonal Light", showBackground = true)
@Composable
fun CacBannerCleanBranchTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacBannerCleanBranchSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerCleanBranch Tonal Dark", showBackground = true)
@Composable
fun CacBannerCleanBranchTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacBannerCleanBranchSample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerChangesOnly Tonal Light", showBackground = true)
@Composable
fun CacBannerChangesOnlyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacBannerChangesOnlySample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerChangesOnly Tonal Dark", showBackground = true)
@Composable
fun CacBannerChangesOnlyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacBannerChangesOnlySample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerStepsOnly Tonal Light", showBackground = true)
@Composable
fun CacBannerStepsOnlyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacBannerStepsOnlySample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerStepsOnly Tonal Dark", showBackground = true)
@Composable
fun CacBannerStepsOnlyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacBannerStepsOnlySample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerPrsOnly Tonal Light", showBackground = true)
@Composable
fun CacBannerPrsOnlyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacBannerPrsOnlySample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerPrsOnly Tonal Dark", showBackground = true)
@Composable
fun CacBannerPrsOnlyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacBannerPrsOnlySample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerBranchOnly Tonal Light", showBackground = true)
@Composable
fun CacBannerBranchOnlyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacBannerBranchOnlySample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerBranchOnly Tonal Dark", showBackground = true)
@Composable
fun CacBannerBranchOnlyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacBannerBranchOnlySample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerInSitu Tonal Light", showBackground = true)
@Composable
fun CacBannerInSituTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        CacBannerInSituSample()
    }
}

@PreviewTest
@Preview(name = "CacBannerInSitu Tonal Dark", showBackground = true)
@Composable
fun CacBannerInSituTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        CacBannerInSituSample()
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
        EnclaveGlassHost { CacChooserBrowseSample(repoPicker = GitHubRepoPickerUiState.Disconnected()) }
    }
}

@PreviewTest
@Preview(name = "CacChooserBrowsePickerUnavailable Tonal Dark", showBackground = true)
@Composable
fun CacChooserBrowsePickerUnavailableTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserBrowseSample(repoPicker = GitHubRepoPickerUiState.Disconnected()) }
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

@PreviewTest
@Preview(name = "CacChooserDetailFresh Tonal Light", showBackground = true)
@Composable
fun CacChooserDetailFreshTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserDetailFreshSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserDetailFresh Tonal Dark", showBackground = true)
@Composable
fun CacChooserDetailFreshTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserDetailFreshSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserDetailBranch Tonal Light", showBackground = true)
@Composable
fun CacChooserDetailBranchTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserDetailBranchSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserDetailBranch Tonal Dark", showBackground = true)
@Composable
fun CacChooserDetailBranchTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserDetailBranchSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserDetailResume Tonal Light", showBackground = true)
@Composable
fun CacChooserDetailResumeTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserDetailResumeSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserDetailResume Tonal Dark", showBackground = true)
@Composable
fun CacChooserDetailResumeTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserDetailResumeSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserDetailLoading Tonal Light", showBackground = true)
@Composable
fun CacChooserDetailLoadingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserDetailLoadingSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserDetailLoading Tonal Dark", showBackground = true)
@Composable
fun CacChooserDetailLoadingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserDetailLoadingSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserDetailFailed Tonal Light", showBackground = true)
@Composable
fun CacChooserDetailFailedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacChooserDetailFailedSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooserDetailFailed Tonal Dark", showBackground = true)
@Composable
fun CacChooserDetailFailedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacChooserDetailFailedSample() }
    }
}

@PreviewTest
@Preview(name = "CacStepsSheetMixed Tonal Light", showBackground = true)
@Composable
fun CacStepsSheetMixedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacStepsSheetMixedSample() }
    }
}

@PreviewTest
@Preview(name = "CacStepsSheetMixed Tonal Dark", showBackground = true)
@Composable
fun CacStepsSheetMixedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacStepsSheetMixedSample() }
    }
}

@PreviewTest
@Preview(name = "CacStepsSheetAllComplete Tonal Light", showBackground = true)
@Composable
fun CacStepsSheetAllCompleteTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacStepsSheetAllCompleteSample() }
    }
}

@PreviewTest
@Preview(name = "CacStepsSheetAllComplete Tonal Dark", showBackground = true)
@Composable
fun CacStepsSheetAllCompleteTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacStepsSheetAllCompleteSample() }
    }
}

@PreviewTest
@Preview(name = "CacStepsSheetSingle Tonal Light", showBackground = true)
@Composable
fun CacStepsSheetSingleTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacStepsSheetSingleSample() }
    }
}

@PreviewTest
@Preview(name = "CacStepsSheetSingle Tonal Dark", showBackground = true)
@Composable
fun CacStepsSheetSingleTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacStepsSheetSingleSample() }
    }
}

@PreviewTest
@Preview(name = "CacStepsSheetEmpty Tonal Light", showBackground = true)
@Composable
fun CacStepsSheetEmptyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { CacStepsSheetEmptySample() }
    }
}

@PreviewTest
@Preview(name = "CacStepsSheetEmpty Tonal Dark", showBackground = true)
@Composable
fun CacStepsSheetEmptyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { CacStepsSheetEmptySample() }
    }
}

@PreviewTest
@Preview(name = "CacBannerCompleteInSitu Tonal Light", showBackground = true)
@Composable
fun CacBannerCompleteInSituTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        CacBannerCompleteInSituSample()
    }
}

@PreviewTest
@Preview(name = "CacBannerCompleteInSitu Tonal Dark", showBackground = true)
@Composable
fun CacBannerCompleteInSituTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        CacBannerCompleteInSituSample()
    }
}

@Composable
private fun CacDockSample(banner: CacSessionBannerUi) {
    Column(modifier = Modifier.width(400.dp)) {
        CacSessionBanner(
            banner = banner,
            callbacks = CacSessionBannerCallbacks(onStopClick = {}, onDismiss = {}),
        )
    }
}

@Composable
private fun CacBannerRunningSample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.RUNNING,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            branch = "enc-1032-gateway",
            changes = CacDockChangesUi(additions = 409, deletions = 111),
            steps = CacDockStepsUi(done = 12, total = 13),
            pullRequests = CacDockPullRequestsUi(total = 6, open = 1),
        ),
    )
}

@Composable
private fun CacBannerCompleteSample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.COMPLETE,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            branch = "enc-1032-gateway",
            changes = CacDockChangesUi(additions = 91, deletions = 103),
            steps = CacDockStepsUi(done = 13, total = 13),
            pullRequests = CacDockPullRequestsUi(total = 6, open = 0),
        ),
    )
}

@Composable
private fun CacBannerStartingSample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.STARTING,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            branch = "enc-1032-gateway",
            changes = CacDockChangesUi(additions = 0, deletions = 0),
        ),
    )
}

@Composable
private fun CacBannerFailedSample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.FAILED,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            branch = "enc-1032-gateway",
            changes = CacDockChangesUi(additions = 17, deletions = 3),
            steps = CacDockStepsUi(done = 4, total = 9),
        ),
    )
}

@Composable
private fun CacBannerStoppedSample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.STOPPED,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            branch = "enc-1032-gateway",
        ),
    )
}

@Composable
private fun CacDockSavingSample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.RUNNING,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            branch = "enc-1492-checkpoint-stop",
            changes = CacDockChangesUi(additions = 409, deletions = 111),
            steps = CacDockStepsUi(done = 12, total = 13),
            pullRequests = CacDockPullRequestsUi(total = 6, open = 1),
            stopState = CacDockStopStateUi.Saving,
        ),
    )
}

@Composable
private fun CacDockSaveFailedSample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.RUNNING,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            branch = "enc-1492-checkpoint-stop",
            changes = CacDockChangesUi(additions = 409, deletions = 111),
            steps = CacDockStepsUi(done = 12, total = 13),
            pullRequests = CacDockPullRequestsUi(total = 6, open = 1),
            stopState = CacDockStopStateUi.Failed,
        ),
    )
}

@Composable
private fun CacDockSavedBranchDateSample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.STOPPED,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            branch = "enc-1492-checkpoint-stop",
            stopState =
                CacDockStopStateUi.Saved(branch = "enc-1492-checkpoint-stop", dateLabel = "Jan 2"),
        ),
    )
}

@Composable
private fun CacDockSavedDateOnlySample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.STOPPED,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            branch = "enc-1492-checkpoint-stop",
            stopState = CacDockStopStateUi.Saved(branch = null, dateLabel = "Jan 2"),
        ),
    )
}

@Composable
private fun CacDockSavedLongBranchSample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.STOPPED,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            branch = "feature/enc-1492-a-very-long-checkpoint-branch-name",
            stopState =
                CacDockStopStateUi.Saved(
                    branch = "feature/enc-1492-a-very-long-checkpoint-branch-name",
                    dateLabel = "Jan 2",
                ),
        ),
    )
}

@Composable
private fun CacBannerLongTruncationSample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.RUNNING,
            environment = "very-long-environment-name-for-cac-live-testing",
            project = "shippopotamuslabs/a-very-long-repository-name-for-truncation",
            branch = "feature/enc-1425-a-very-long-branch-name-that-keeps-scrolling",
            changes = CacDockChangesUi(additions = 409, deletions = 111),
            steps = CacDockStepsUi(done = 12, total = 13),
            pullRequests = CacDockPullRequestsUi(total = 6, open = 1),
        ),
    )
}

@Composable
private fun CacBannerCleanBranchSample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.RUNNING,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            branch = "enc-1032-resolver-split",
            changes = CacDockChangesUi(additions = 0, deletions = 0),
            pullRequests = CacDockPullRequestsUi(total = 6, open = 1),
        ),
    )
}

@Composable
private fun CacBannerChangesOnlySample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.RUNNING,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            changes = CacDockChangesUi(additions = 409, deletions = 111),
        ),
    )
}

@Composable
private fun CacBannerStepsOnlySample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.RUNNING,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            steps = CacDockStepsUi(done = 12, total = 13),
        ),
    )
}

@Composable
private fun CacBannerPrsOnlySample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.RUNNING,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            pullRequests = CacDockPullRequestsUi(total = 6, open = 1),
        ),
    )
}

@Composable
private fun CacBannerBranchOnlySample() {
    CacDockSample(
        CacSessionBannerUi(
            phase = CacSessionPhaseUi.RUNNING,
            environment = "cac-live-test",
            project = "shippopotamuslabs/enclave",
            branch = "enc-1032-gateway",
        ),
    )
}

@Composable
private fun CacBannerInSituSample() {
    ChatScreenSample(
        uiState =
            chatScreenSampleState(
                isReadOnly = false,
                secondMessageText = "Show me the session dock",
            ).copy(
                cacSession =
                    CacSessionUiState(
                        banner =
                            CacSessionBannerUi(
                                phase = CacSessionPhaseUi.RUNNING,
                                environment = "cac-live-test",
                                project = "shippopotamuslabs/enclave",
                                branch = "enc-1032-gateway",
                                changes = CacDockChangesUi(additions = 409, deletions = 111),
                                steps = CacDockStepsUi(done = 12, total = 13),
                                pullRequests = CacDockPullRequestsUi(total = 6, open = 1),
                            ),
                        access = CacAccessUi.Live,
                    ),
            ),
        useHost = true,
    )
}

@Composable
private fun CacChooserBrowseSample(
    repoPicker: GitHubRepoPickerUiState =
        GitHubRepoPickerUiState.Ready(
            listOf("shippopotamuslabs/enclave", "shippopotamuslabs/stratum"),
        ),
) {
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
                    repoPicker = repoPicker,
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

@Composable
private fun CacChooserDetailSample(detail: CacChooserStepUi.EnvironmentDetail) {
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
                    step = detail,
                ),
            onEnvironmentSelected = {},
            onStartClick = {},
        )
    }
}

private val CacChooserDetailBranchesState =
    CacBranchesLoadStateUi.Loaded(
        defaultBranch = "trunk",
        branches =
            listOf(
                CacBranchRowUi(name = "trunk", shortSha = "1111111", isDefault = true, isProtected = true),
                CacBranchRowUi(name = "feat/drilldown", shortSha = "2222222"),
                CacBranchRowUi(name = "fix/widget-alignment", shortSha = "3333333"),
            ),
    )

private val CacChooserDetailCheckpointsState =
    CacCheckpointsLoadStateUi.Loaded(
        groups =
            listOf(
                CacCheckpointBranchGroupUi(
                    branch = "feat/drilldown",
                    checkpoints =
                        listOf(
                            CacCheckpointItemUi(
                                checkpointId = "cp-2",
                                branch = "feat/drilldown",
                                title = "Drill-down work",
                                takenAtLabel = "Jan 2, 2027",
                                takenAtEpochMs = 1767312000000L,
                                dirtyAtCapture = true,
                                daysUntilExpiry = 10,
                                isExpired = false,
                                isUpstreamDeleted = false,
                            ),
                            CacCheckpointItemUi(
                                checkpointId = "cp-1",
                                branch = "feat/drilldown",
                                title = "Earlier checkpoint",
                                takenAtLabel = "Jan 1, 2027",
                                takenAtEpochMs = 1767225600000L,
                                dirtyAtCapture = false,
                                daysUntilExpiry = 9,
                                isExpired = false,
                                isUpstreamDeleted = false,
                            ),
                        ),
                    isUpstreamDeleted = false,
                    allExpired = false,
                ),
                CacCheckpointBranchGroupUi(
                    branch = "feature/old",
                    checkpoints =
                        listOf(
                            CacCheckpointItemUi(
                                checkpointId = "cp-0",
                                branch = "feature/old",
                                title = "Old session",
                                takenAtLabel = "Dec 20, 2026",
                                takenAtEpochMs = 1766188800000L,
                                dirtyAtCapture = false,
                                daysUntilExpiry = 0,
                                isExpired = true,
                                isUpstreamDeleted = false,
                            ),
                        ),
                    isUpstreamDeleted = false,
                    allExpired = true,
                ),
            ),
        hasAnyActive = true,
        hasAnyExpired = true,
    )

@Composable
private fun CacChooserDetailFreshSample() {
    CacChooserDetailSample(
        CacChooserStepUi.EnvironmentDetail(
            environmentName = "enclave",
            mode = CacChooserModeUi.FRESH,
            branchesState = CacChooserDetailBranchesState,
            checkpointsState = CacChooserDetailCheckpointsState,
        ),
    )
}

@Composable
private fun CacChooserDetailBranchSample() {
    CacChooserDetailSample(
        CacChooserStepUi.EnvironmentDetail(
            environmentName = "enclave",
            mode = CacChooserModeUi.BRANCH,
            selectedBranch = "feat/drilldown",
            branchesState = CacChooserDetailBranchesState,
            checkpointsState = CacChooserDetailCheckpointsState,
        ),
    )
}

@Composable
private fun CacChooserDetailResumeSample() {
    CacChooserDetailSample(
        CacChooserStepUi.EnvironmentDetail(
            environmentName = "enclave",
            mode = CacChooserModeUi.RESUME,
            selectedCheckpointId = "cp-2",
            branchesState = CacChooserDetailBranchesState,
            checkpointsState = CacChooserDetailCheckpointsState,
        ),
    )
}

@Composable
private fun CacChooserDetailLoadingSample() {
    CacChooserDetailSample(
        CacChooserStepUi.EnvironmentDetail(
            environmentName = "enclave",
            mode = CacChooserModeUi.BRANCH,
            branchesState = CacBranchesLoadStateUi.Loading,
            checkpointsState = CacCheckpointsLoadStateUi.Loading,
        ),
    )
}

@Composable
private fun CacChooserDetailFailedSample() {
    CacChooserDetailSample(
        CacChooserStepUi.EnvironmentDetail(
            environmentName = "enclave",
            mode = CacChooserModeUi.RESUME,
            selectedCheckpointId = "cp-2",
            branchesState = CacChooserDetailBranchesState,
            checkpointsState = CacChooserDetailCheckpointsState,
            restoreState =
                CacRestoreStateUi.Failed(
                    checkpointId = "cp-2",
                    errorCode = "checkpoint_expired",
                    detail = "Checkpoint expired on Jan 1",
                ),
        ),
    )
}

@Composable
private fun CacStepsSheetSample(rows: List<CacStepRowUi>) {
    EnclaveStagedSheet {
        CacStepsSheetContent(
            steps =
                CacStepsSheetUiState(
                    visible = true,
                    branch = "enc-1032-gateway",
                    rows = rows,
                ),
        )
    }
}

private const val CacStepsReadContractsText =
    "Read contracts, ticket, and current CAC settings/client code"
private const val CacStepsRemoveConfigText =
    "Remove CAC config UI and wire gateway + auth/entitlement gating"
private const val CacStepsSplittingPrText = "Splitting PR under Chomp 2,000-line gate"

@Composable
private fun CacStepsSheetMixedSample() {
    CacStepsSheetSample(
        rows =
            listOf(
                CacStepRowUi(text = CacStepsReadContractsText, kind = CacStepKindUi.DONE),
                CacStepRowUi(
                    text = "Set ENC-1032 In Progress and create feature branch",
                    kind = CacStepKindUi.DONE,
                ),
                CacStepRowUi(text = CacStepsRemoveConfigText, kind = CacStepKindUi.DONE),
                CacStepRowUi(
                    text = "Update CacEndpointResolver to gateway-only path",
                    kind = CacStepKindUi.DONE,
                ),
                CacStepRowUi(text = CacStepsSplittingPrText, kind = CacStepKindUi.IN_PROGRESS),
                CacStepRowUi(
                    text = "Run goldens + CI, open stacked PR",
                    kind = CacStepKindUi.PENDING,
                ),
                CacStepRowUi(
                    text = "Write the branch-scoped steps sheet and wire the dock tap",
                    kind = CacStepKindUi.PENDING,
                ),
                CacStepRowUi(
                    text = "Record goldens and verify Light and Dark variants",
                    kind = CacStepKindUi.PENDING,
                ),
            ),
    )
}

@Composable
private fun CacStepsSheetAllCompleteSample() {
    CacStepsSheetSample(
        rows =
            listOf(
                CacStepRowUi(text = CacStepsReadContractsText, kind = CacStepKindUi.DONE),
                CacStepRowUi(text = CacStepsRemoveConfigText, kind = CacStepKindUi.DONE),
                CacStepRowUi(
                    text = "Run goldens + CI, open stacked PR",
                    kind = CacStepKindUi.DONE,
                ),
            ),
    )
}

@Composable
private fun CacStepsSheetSingleSample() {
    CacStepsSheetSample(
        rows =
            listOf(
                CacStepRowUi(text = CacStepsSplittingPrText, kind = CacStepKindUi.IN_PROGRESS),
            ),
    )
}

@Composable
private fun CacStepsSheetEmptySample() {
    CacStepsSheetSample(rows = emptyList())
}

@Composable
private fun CacBannerCompleteInSituSample() {
    ChatScreenSample(
        uiState =
            chatScreenSampleState(
                isReadOnly = false,
                secondMessageText = "Show me the session dock",
            ).copy(
                cacSession =
                    CacSessionUiState(
                        banner =
                            CacSessionBannerUi(
                                phase = CacSessionPhaseUi.COMPLETE,
                                environment = "cac-live-test",
                                project = "shippopotamuslabs/enclave",
                                branch = "enc-1032-gateway",
                                changes = CacDockChangesUi(additions = 91, deletions = 103),
                                steps = CacDockStepsUi(done = 13, total = 13),
                                pullRequests = CacDockPullRequestsUi(total = 6, open = 0),
                            ),
                        access = CacAccessUi.Live,
                    ),
            ),
        useHost = true,
    )
}
