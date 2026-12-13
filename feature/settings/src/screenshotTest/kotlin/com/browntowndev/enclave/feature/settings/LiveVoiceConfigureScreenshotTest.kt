package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/**
 * ENC-434 goldens for the live-voice configure detail screen and the
 * providers sheet:
 *
 * - [LiveVoiceConfigureSample] hosted (the SettingsNavigationRoutes
 *   wiring): production [LiveVoiceConfigureScreen] under
 *   `EnclaveGlassHost`, both families x Light/Dark. Tonal exercises the
 *   overlay glass seam (content column as haze source, glazed back
 *   header); Neo renders the solid in-flow header. The same sample
 *   UNHOSTED under Tonal is the glass pair (solid header).
 * - [LiveVoiceProvidersSheetSample] staged via `EnclaveStagedSheet`
 *   around the production [LiveVoiceProvidersSheetContent] (a live
 *   modal sheet records blank in the harness), both families x
 *   Light/Dark.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of
 * detailed content; the blur itself is exercised on device.
 */

@PreviewTest
@Preview(name = "LiveVoiceConfigure Tonal Light", showBackground = true)
@Composable
fun LiveVoiceConfigureTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { LiveVoiceConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "LiveVoiceConfigure Tonal Dark", showBackground = true)
@Composable
fun LiveVoiceConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { LiveVoiceConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "LiveVoiceConfigure Neo Light", showBackground = true)
@Composable
fun LiveVoiceConfigureNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { LiveVoiceConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "LiveVoiceConfigure Neo Dark", showBackground = true)
@Composable
fun LiveVoiceConfigureNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { LiveVoiceConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "LiveVoiceConfigure Tonal Solid Light", showBackground = true)
@Composable
fun LiveVoiceConfigureTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        LiveVoiceConfigureSample()
    }
}

@PreviewTest
@Preview(name = "LiveVoiceConfigure Tonal Solid Dark", showBackground = true)
@Composable
fun LiveVoiceConfigureTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        LiveVoiceConfigureSample()
    }
}

@PreviewTest
@Preview(name = "LiveVoiceProvidersSheet Tonal Light", showBackground = true)
@Composable
fun LiveVoiceProvidersSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        LiveVoiceProvidersSheetSample()
    }
}

@PreviewTest
@Preview(name = "LiveVoiceProvidersSheet Tonal Dark", showBackground = true)
@Composable
fun LiveVoiceProvidersSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        LiveVoiceProvidersSheetSample()
    }
}

@PreviewTest
@Preview(name = "LiveVoiceProvidersSheet Neo Light", showBackground = true)
@Composable
fun LiveVoiceProvidersSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        LiveVoiceProvidersSheetSample()
    }
}

@PreviewTest
@Preview(name = "LiveVoiceProvidersSheet Neo Dark", showBackground = true)
@Composable
fun LiveVoiceProvidersSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        LiveVoiceProvidersSheetSample()
    }
}

@Composable
private fun LiveVoiceConfigureSample() {
    // LocalContentColor mirrors the app root; previews have no enclosing
    // content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        LiveVoiceConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    liveVoiceProviderEditor =
                        LiveVoiceProviderEditorUiState(
                            assetDraft =
                                LiveVoiceProviderAssetUi(
                                    displayName = "My OpenAI Live Voice",
                                    provider = ApiProvider.OPENAI.toAssignmentUi(),
                                    voiceName = "alloy",
                                    modelName = "gpt-4o-realtime-preview",
                                ),
                        ),
                ),
            apiKey = "test-key",
            onNavigateBack = {},
            onLiveVoiceAssetFieldChange = {},
            onApiKeyChange = {},
            onSelectReusableApiCredential = {},
            onSaveLiveVoiceProvider = {},
            onFetchLiveVoiceModels = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
        )
    }
}

@Composable
private fun LiveVoiceProvidersSheetSample() {
    EnclaveStagedSheet {
        LiveVoiceProvidersSheetContent(
            assets =
                MockSettingsData.baseUiState.liveVoiceProvidersSheet.assets +
                    LiveVoiceProviderAssetUi(
                        id = "lv-2",
                        displayName = "My OpenAI Live Voice",
                        provider = ApiProvider.OPENAI.toAssignmentUi(),
                        voiceName = "alloy",
                    ),
            onDismiss = {},
            onSelectAsset = {},
            onAddAsset = {},
            onDeleteAssetRequest = {},
        )
    }
}
