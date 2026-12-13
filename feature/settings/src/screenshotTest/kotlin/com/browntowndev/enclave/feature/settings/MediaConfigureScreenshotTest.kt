package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/**
 * ENC-435 goldens for the media-configure detail screen and its sheets:
 *
 * - [MediaConfigureSample] hosted (the SettingsNavigationRoutes
 *   wiring): production [MediaConfigureScreen] under `EnclaveGlassHost`,
 *   both families x Light/Dark. Tonal exercises the overlay glass seam
 *   (content column as haze source, glazed back header); Neo renders the
 *   solid in-flow header. The same sample UNHOSTED under Tonal is the
 *   glass pair (solid header).
 * - [MediaProvidersSheetSample] and [VisionSettingsSheetSample] staged
 *   via `EnclaveStagedSheet` around the production sheet bodies (a live
 *   modal sheet records blank in the harness), both families x
 *   Light/Dark.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of
 * detailed content; the blur itself is exercised on device.
 */

@PreviewTest
@Preview(name = "MediaConfigure Tonal Light", showBackground = true)
@Composable
fun MediaConfigureTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { MediaConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "MediaConfigure Tonal Dark", showBackground = true)
@Composable
fun MediaConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { MediaConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "MediaConfigure Neo Light", showBackground = true)
@Composable
fun MediaConfigureNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { MediaConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "MediaConfigure Neo Dark", showBackground = true)
@Composable
fun MediaConfigureNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { MediaConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "MediaConfigure Tonal Solid Light", showBackground = true)
@Composable
fun MediaConfigureTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        MediaConfigureSample()
    }
}

@PreviewTest
@Preview(name = "MediaConfigure Tonal Solid Dark", showBackground = true)
@Composable
fun MediaConfigureTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        MediaConfigureSample()
    }
}

@PreviewTest
@Preview(name = "MediaProvidersSheet Tonal Light", showBackground = true)
@Composable
fun MediaProvidersSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        MediaProvidersSheetSample()
    }
}

@PreviewTest
@Preview(name = "MediaProvidersSheet Tonal Dark", showBackground = true)
@Composable
fun MediaProvidersSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        MediaProvidersSheetSample()
    }
}

@PreviewTest
@Preview(name = "MediaProvidersSheet Neo Light", showBackground = true)
@Composable
fun MediaProvidersSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        MediaProvidersSheetSample()
    }
}

@PreviewTest
@Preview(name = "MediaProvidersSheet Neo Dark", showBackground = true)
@Composable
fun MediaProvidersSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        MediaProvidersSheetSample()
    }
}

@PreviewTest
@Preview(name = "VisionSettingsSheet Tonal Light", showBackground = true)
@Composable
fun VisionSettingsSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        VisionSettingsSheetSample()
    }
}

@PreviewTest
@Preview(name = "VisionSettingsSheet Tonal Dark", showBackground = true)
@Composable
fun VisionSettingsSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        VisionSettingsSheetSample()
    }
}

@PreviewTest
@Preview(name = "VisionSettingsSheet Neo Light", showBackground = true)
@Composable
fun VisionSettingsSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        VisionSettingsSheetSample()
    }
}

@PreviewTest
@Preview(name = "VisionSettingsSheet Neo Dark", showBackground = true)
@Composable
fun VisionSettingsSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        VisionSettingsSheetSample()
    }
}

@Composable
private fun MediaConfigureSample() {
    // LocalContentColor mirrors the app root; previews have no enclosing
    // content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        MediaConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    mediaProviderEditor =
                        MediaProviderEditorUiState(
                            assetDraft =
                                MediaProviderAssetUi(
                                    displayName = "OpenAI Images 2",
                                    provider = ApiProvider.OPENAI.toAssignmentUi(),
                                    capability = MediaCapability.IMAGE.toAssignmentUi(),
                                    modelName = "gpt-image-1",
                                    tasks = setOf(MediaTask.TEXT_TO_IMAGE.toAssignmentUi()),
                                ),
                        ),
                ),
            apiKey = "test-key",
            onNavigateBack = {},
            onMediaAssetFieldChange = {},
            onApiKeyChange = {},
            onSelectReusableApiCredential = {},
            onFetchMediaModels = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
            onSaveMediaProvider = {},
        )
    }
}

@Composable
private fun MediaProvidersSheetSample() {
    EnclaveStagedSheet {
        MediaProvidersSheetContent(
            assets =
                MockSettingsData.baseUiState.mediaProvidersSheet.assets +
                    MediaProviderAssetUi(
                        id = "media-1",
                        displayName = "OpenAI Images 2",
                        provider = ApiProvider.OPENAI.toAssignmentUi(),
                        capability = MediaCapability.IMAGE.toAssignmentUi(),
                        modelName = "gpt-image-1",
                    ),
            onDismiss = {},
            onSelectAsset = {},
            onAddAsset = {},
            onDeleteAssetRequest = {},
        )
    }
}

@Composable
private fun VisionSettingsSheetSample() {
    EnclaveStagedSheet {
        VisionSettingsSheetContent(
            subtitle = "OpenAI Primary • gpt-4o",
            onDismiss = {},
            onOpenAssignmentPicker = {},
        )
    }
}
