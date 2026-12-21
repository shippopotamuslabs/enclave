package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * ENC-437 goldens for the model-configure (per type) detail screen and
 * its role-assignment sheet:
 *
 * - [ModelConfigurationSample] hosted (the SettingsNavigationRoutes
 *   wiring): production [ModelConfigurationScreen] under
 *   `EnclaveGlassHost`, both families x Light/Dark. Tonal exercises the
 *   overlay glass seam (content list as haze source, glazed back
 *   header over the assignment rows); Neo renders the solid in-flow
 *   header. The same sample UNHOSTED under Tonal is the glass pair
 *   (solid header).
 * - [AssignmentSheetSample] staged via `EnclaveStagedSheet` around the
 *   production [AssignmentSelectionContent] body (a live modal sheet
 *   records blank in the harness), both families x Light/Dark. The
 *   sheet already rides `EnclaveModalBottomSheet` chrome; the sample
 *   carries local + API assets so the tab row and asset cards render.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of
 * detailed content; the blur itself is exercised on device.
 */

@PreviewTest
@Preview(name = "ModelConfiguration Tonal Light", showBackground = true)
@Composable
fun ModelConfigurationTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { ModelConfigurationSample() }
    }
}

@PreviewTest
@Preview(name = "ModelConfiguration Tonal Dark", showBackground = true)
@Composable
fun ModelConfigurationTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { ModelConfigurationSample() }
    }
}

@PreviewTest
@Preview(name = "ModelConfiguration Neo Light", showBackground = true)
@Composable
fun ModelConfigurationNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { ModelConfigurationSample() }
    }
}

@PreviewTest
@Preview(name = "ModelConfiguration Neo Dark", showBackground = true)
@Composable
fun ModelConfigurationNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { ModelConfigurationSample() }
    }
}

@PreviewTest
@Preview(name = "ModelConfiguration Tonal Solid Light", showBackground = true)
@Composable
fun ModelConfigurationTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ModelConfigurationSample()
    }
}

@PreviewTest
@Preview(name = "ModelConfiguration Tonal Solid Dark", showBackground = true)
@Composable
fun ModelConfigurationTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ModelConfigurationSample()
    }
}

@PreviewTest
@Preview(name = "AssignmentSheet Tonal Light", showBackground = true)
@Composable
fun AssignmentSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        AssignmentSheetSample()
    }
}

@PreviewTest
@Preview(name = "AssignmentSheet Tonal Dark", showBackground = true)
@Composable
fun AssignmentSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        AssignmentSheetSample()
    }
}

@PreviewTest
@Preview(name = "AssignmentSheet Neo Light", showBackground = true)
@Composable
fun AssignmentSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        AssignmentSheetSample()
    }
}

@PreviewTest
@Preview(name = "AssignmentSheet Neo Dark", showBackground = true)
@Composable
fun AssignmentSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        AssignmentSheetSample()
    }
}

@Composable
private fun ModelConfigurationSample() {
    // LocalContentColor mirrors the app root; previews have no enclosing
    // content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        ModelConfigurationScreen(
            uiState = MockSettingsData.baseUiState,
            onNavigateBack = {},
            onSetDefaultModel = { _, _, _, _, _, _, _ -> },
            onShowAssignmentDialog = { _, _ -> },
        )
    }
}

@Composable
private fun AssignmentSheetSample() {
    EnclaveStagedSheet {
        AssignmentSelectionContent(
            slotLabel = "Main",
            localAssets = MockSettingsData.localModels,
            apiAssets = MockSettingsData.apiModels,
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            onDismiss = {},
            onSelect = { _, _, _, _, _, _ -> },
        )
    }
}
