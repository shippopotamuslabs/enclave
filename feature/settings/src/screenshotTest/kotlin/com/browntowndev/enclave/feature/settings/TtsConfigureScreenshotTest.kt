package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/**
 * ENC-433 goldens for the TTS configure detail screen and provider sheet:
 *
 * - [TtsConfigureSample] hosted (the SettingsNavigationRoutes wiring):
 *   production [TtsConfigureScreen] under `EnclaveGlassHost`, both
 *   families x Light/Dark. Tonal exercises the overlay glass seam
 *   (content column as haze source, glazed back header); Neo renders
 *   the solid in-flow header.
 * - The same sample UNHOSTED under Tonal (the glass pair): no glass
 *   host, so the header renders solid — hosted vs solid proves the seam.
 * - [TtsProvidersSheetContent] (the extracted sheet body): production
 *   provider rows both families x Light/Dark.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of detailed
 * content; the blur itself is exercised on device.
 */

@PreviewTest
@Preview(name = "TtsConfigure Tonal Light", showBackground = true)
@Composable
fun TtsConfigureTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { TtsConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "TtsConfigure Tonal Dark", showBackground = true)
@Composable
fun TtsConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { TtsConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "TtsConfigure Neo Light", showBackground = true)
@Composable
fun TtsConfigureNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { TtsConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "TtsConfigure Neo Dark", showBackground = true)
@Composable
fun TtsConfigureNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { TtsConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "TtsConfigure Tonal Solid Light", showBackground = true)
@Composable
fun TtsConfigureTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        TtsConfigureSample()
    }
}

@PreviewTest
@Preview(name = "TtsConfigure Tonal Solid Dark", showBackground = true)
@Composable
fun TtsConfigureTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        TtsConfigureSample()
    }
}

@PreviewTest
@Preview(name = "TtsSheet Tonal Light", showBackground = true)
@Composable
fun TtsSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        TtsProvidersSheetSample()
    }
}

@PreviewTest
@Preview(name = "TtsSheet Tonal Dark", showBackground = true)
@Composable
fun TtsSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        TtsProvidersSheetSample()
    }
}

@PreviewTest
@Preview(name = "TtsSheet Neo Light", showBackground = true)
@Composable
fun TtsSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        TtsProvidersSheetSample()
    }
}

@PreviewTest
@Preview(name = "TtsSheet Neo Dark", showBackground = true)
@Composable
fun TtsSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        TtsProvidersSheetSample()
    }
}

@Composable
private fun TtsConfigureSample() {
    // LocalContentColor mirrors the app root the other settings samples
    // pin; previews have no enclosing content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        TtsConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    ttsProviderEditor =
                        TtsProviderEditorUiState(
                            assetDraft =
                                TtsProviderAssetUi(
                                    displayName = "My Google TTS",
                                    provider = ApiProvider.GOOGLE.toAssignmentUi(),
                                    voiceName = "Puck",
                                    modelName = "gemini-3.1-flash-tts-preview",
                                ),
                        ),
                ),
            apiKey = "test-key",
            onNavigateBack = {},
            onTtsAssetFieldChange = {},
            onApiKeyChange = {},
            onSelectReusableApiCredential = {},
            onSaveTtsProvider = {},
            onFetchApiModels = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
        )
    }
}

@Composable
private fun TtsProvidersSheetSample() {
    EnclaveStagedSheet {
        TtsProvidersSheetContent(
            assets =
                MockSettingsData.baseUiState.ttsProvidersSheet.assets +
                    TtsProviderAssetUi(
                        id = "tts-2",
                        displayName = "My Google TTS",
                        provider = ApiProvider.GOOGLE.toAssignmentUi(),
                        voiceName = "Puck",
                    ),
            onDismiss = {},
            onSelectAsset = {},
            onAddProvider = {},
            onDeleteAsset = {},
        )
    }
}
