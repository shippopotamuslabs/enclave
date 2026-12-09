package com.browntowndev.enclave.feature.studio

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.feature.studio.components.StudioOptionsSheetContent

/** Seed goldens for :feature:studio — options sheet leaf, music state (ENC-447). */
@PreviewTest
@Preview(name = "StudioSeed Tonal Light", showBackground = true)
@Composable
fun StudioSeedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        StudioSeedContent()
    }
}

@PreviewTest
@Preview(name = "StudioSeed Tonal Dark", showBackground = true)
@Composable
fun StudioSeedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        StudioSeedContent()
    }
}

@PreviewTest
@Preview(name = "StudioSeed Neo Light", showBackground = true)
@Composable
fun StudioSeedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        StudioSeedContent()
    }
}

@PreviewTest
@Preview(name = "StudioSeed Neo Dark", showBackground = true)
@Composable
fun StudioSeedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        StudioSeedContent()
    }
}

@Composable
private fun StudioSeedContent() {
    Surface(color = MaterialTheme.colorScheme.surface) {
        StudioOptionsSheetContent(
            state = StudioUiState(mediaType = StudioMediaTypeUi.MUSIC),
            onDismiss = {},
            onUpdateSettings = {},
            onContinualModeChange = {},
            onMediaTypeChange = {},
            onTemplateSelected = {},
            onOpenModelPicker = {},
            onStageModelSelection = {},
            onConfirmModelSelection = {},
            onCancelModelPicker = {},
        )
    }
}
