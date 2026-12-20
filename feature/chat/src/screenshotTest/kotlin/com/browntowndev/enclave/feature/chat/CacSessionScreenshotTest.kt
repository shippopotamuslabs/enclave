package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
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
@Preview(name = "CacChooser Tonal Light", showBackground = true)
@Composable
fun CacChooserTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooser Tonal Dark", showBackground = true)
@Composable
fun CacChooserTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacChooserSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooser Neo Light", showBackground = true)
@Composable
fun CacChooserNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserSample() }
    }
}

@PreviewTest
@Preview(name = "CacChooser Neo Dark", showBackground = true)
@Composable
fun CacChooserNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacChooserSample() }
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
private fun CacChooserSample() {
    EnclaveStagedSheet {
        CacSessionChooserContent(
            chooser =
                CacSessionChooserUiState(
                    environments = listOf("stratum", "cac-live-test", "default"),
                    selectedEnvironment = "stratum",
                    project = "cac-live-test",
                ),
            onEnvironmentSelected = {},
            onProjectChange = {},
            onStartClick = {},
        )
    }
}
