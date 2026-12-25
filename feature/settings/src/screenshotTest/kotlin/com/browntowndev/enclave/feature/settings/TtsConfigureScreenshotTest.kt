package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionTab
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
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
 * - The TTS assignment picker in both account modes: signed-in lists
 *   the Enclave Cloud entry beside the BYOK voice; signed-out lists
 *   the BYOK voice only.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of detailed
 * content; the blur itself is exercised on device.
 */

@PreviewTest
@Preview(name = "TtsConfigure Tonal Light", showBackground = true)
@Composable
fun TtsConfigureTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { TtsConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "TtsConfigure Tonal Dark", showBackground = true)
@Composable
fun TtsConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { TtsConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "TtsConfigure Tonal Solid Light", showBackground = true)
@Composable
fun TtsConfigureTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false) {
        TtsConfigureSample()
    }
}

@PreviewTest
@Preview(name = "TtsConfigure Tonal Solid Dark", showBackground = true)
@Composable
fun TtsConfigureTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        TtsConfigureSample()
    }
}

@PreviewTest
@Preview(name = "TtsSheet Tonal Light", showBackground = true)
@Composable
fun TtsSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        TtsProvidersSheetSample()
    }
}

@PreviewTest
@Preview(name = "TtsSheet Tonal Dark", showBackground = true)
@Composable
fun TtsSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        TtsProvidersSheetSample()
    }
}

@PreviewTest
@Preview(name = "TtsPickerCloudVisible Tonal Light", showBackground = true)
@Composable
fun TtsPickerCloudVisibleTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        TtsPickerSample(signedIn = true)
    }
}

@PreviewTest
@Preview(name = "TtsPickerCloudVisible Tonal Dark", showBackground = true)
@Composable
fun TtsPickerCloudVisibleTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        TtsPickerSample(signedIn = true)
    }
}

@PreviewTest
@Preview(name = "TtsPickerLocalOnly Tonal Light", showBackground = true)
@Composable
fun TtsPickerLocalOnlyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        TtsPickerSample(signedIn = false)
    }
}

@PreviewTest
@Preview(name = "TtsPickerLocalOnly Tonal Dark", showBackground = true)
@Composable
fun TtsPickerLocalOnlyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        TtsPickerSample(signedIn = false)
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
private fun TtsPickerSample(signedIn: Boolean) {
    val mapper = TtsProviderAssetUiMapper()
    val byok =
        mapper.map(
            asset =
                TtsProviderAsset(
                    id = TtsProviderId("tts-1"),
                    displayName = "Default OpenAI TTS",
                    provider = ApiProvider.OPENAI,
                    voiceName = "alloy",
                    modelName = null,
                    baseUrl = null,
                    credentialAlias = "alias-1",
                ),
            isDefault = true,
        )
    val pickerAssets =
        listOf(byok) +
            listOfNotNull(
                providedTtsAssetUi(
                    ttsProviderAssetUiMapper = mapper,
                    isSignedIn = signedIn,
                    isDefault = false,
                ),
            )
    EnclaveStagedSheet {
        AssignmentSelectionContent(
            slotLabel = "Text-to-Speech",
            localAssets = emptyList(),
            apiAssets = emptyList(),
            ttsAssets = pickerAssets,
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            initialTab = AssignmentSelectionTab.Tts,
            onDismiss = {},
            onSelect = {},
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
