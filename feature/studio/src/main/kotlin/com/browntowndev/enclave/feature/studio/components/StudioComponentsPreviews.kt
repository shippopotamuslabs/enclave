package com.browntowndev.enclave.feature.studio.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.studio.StudioAspectRatioUi
import com.browntowndev.enclave.feature.studio.StudioCapabilitiesUi
import com.browntowndev.enclave.feature.studio.StudioCapablePresetsUi
import com.browntowndev.enclave.feature.studio.StudioImageSettingsUi
import com.browntowndev.enclave.feature.studio.StudioMediaTypeUi
import com.browntowndev.enclave.feature.studio.StudioModelOptionUi
import com.browntowndev.enclave.feature.studio.StudioOverrideKind
import com.browntowndev.enclave.feature.studio.StudioQualityUi
import com.browntowndev.enclave.feature.studio.StudioTemplateUi
import com.browntowndev.enclave.feature.studio.StudioUiState

@Composable
private fun StudioOptionsSheetPreview(
    state: StudioUiState,
    darkTheme: Boolean? = null,
) {
    EnclaveTheme(darkTheme = darkTheme) {
        Box(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceRaised)) {
            StudioOptionsSheetContent(
                state = state,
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
}

@Preview(showBackground = true, name = "Studio Options - Image (Light)", heightDp = 920)
@Composable
fun PreviewStudioOptionsImage() {
    StudioOptionsSheetPreview(
        state =
            StudioUiState(
                mediaType = StudioMediaTypeUi.IMAGE,
                templates = previewImageTemplates,
                selectedTemplateId = "1",
                settings = StudioImageSettingsUi(),
                capabilities = previewStudioCapabilities,
                continualMode = false,
                activeModelDisplayName = "Juggernaut XL (NPU)",
                hasModelPicker = true,
                resolvedModelTypeLabel = "Image Generation",
            ),
        darkTheme = false,
    )
}

@Preview(showBackground = true, name = "Studio Options - Image (Dark)", heightDp = 920)
@Composable
fun PreviewStudioOptionsImageDark() {
    StudioOptionsSheetPreview(
        state =
            StudioUiState(
                mediaType = StudioMediaTypeUi.IMAGE,
                templates = previewImageTemplates,
                selectedTemplateId = "1",
                settings = StudioImageSettingsUi(),
                capabilities = previewStudioCapabilities,
                continualMode = false,
                activeModelDisplayName = "Juggernaut XL (NPU)",
                hasModelPicker = true,
                resolvedModelTypeLabel = "Image Generation",
            ),
        darkTheme = true,
    )
}

@Preview(showBackground = true, name = "Studio Options - Music", heightDp = 520)
@Composable
fun PreviewStudioOptionsMusic() {
    StudioOptionsSheetPreview(
        state =
            StudioUiState(
                mediaType = StudioMediaTypeUi.MUSIC,
                activeModelDisplayName = "Lyria Music",
                hasModelPicker = true,
                resolvedModelTypeLabel = "Music Generation",
            ),
    )
}

@Preview(showBackground = true, name = "Studio Options - Model Picker", heightDp = 920)
@Composable
fun PreviewStudioOptionsModelPicker() {
    StudioOptionsSheetPreview(
        state =
            StudioUiState(
                mediaType = StudioMediaTypeUi.IMAGE,
                isModelPickerVisible = true,
                selectedModelIdInPicker = "fal-2",
                modelPickerAssets = previewPickerAssets,
                activeModelDisplayName = "Default Image",
                hasModelPicker = true,
                resolvedModelTypeLabel = "Image Generation",
            ),
    )
}

@Preview(showBackground = true, name = "Studio Options - Empty Catalog", heightDp = 760)
@Composable
fun PreviewStudioOptionsEmptyCatalog() {
    StudioOptionsSheetPreview(
        state =
            StudioUiState(
                mediaType = StudioMediaTypeUi.IMAGE,
                isModelPickerVisible = true,
                selectedModelIdInPicker = null,
                modelPickerAssets = StudioCapablePresetsUi.EMPTY,
                resolvedModelTypeLabel = "Image Generation",
            ),
    )
}

private val previewImageTemplates =
    listOf(
        StudioTemplateUi("1", "Cyberpunk", "cyberpunk", "Neon lighting, ", " 8k"),
        StudioTemplateUi("2", "Oil Painting", "oil_painting", "Oil painting of ", " canvas"),
        StudioTemplateUi("3", "Anime", "anime", "Anime style ", " vibrant"),
        StudioTemplateUi("4", "Cinematic", "cinematic", "Cinematic shot ", " dramatic"),
    )

private val previewStudioCapabilities =
    StudioCapabilitiesUi(
        supportedAspectRatios =
            listOf(
                StudioAspectRatioUi.ONE_ONE,
                StudioAspectRatioUi.THREE_FOUR,
                StudioAspectRatioUi.FOUR_THREE,
                StudioAspectRatioUi.NINE_SIXTEEN,
                StudioAspectRatioUi.SIXTEEN_NINE,
                StudioAspectRatioUi.TWO_THREE,
                StudioAspectRatioUi.THREE_TWO,
            ),
        supportedImageQualities = listOf(StudioQualityUi.SPEED, StudioQualityUi.QUALITY),
        supportedVideoQualities = listOf(StudioQualityUi.SPEED, StudioQualityUi.QUALITY),
        supportedVideoResolutions = listOf("720p", "1080p"),
        supportedVideoDurations = listOf(5, 10),
        supportsVideo = true,
    )

private val previewPickerAssets =
    StudioCapablePresetsUi(
        mediaAssets =
            listOf(
                StudioModelOptionUi("fal-1", "Fal Aura", "Image", StudioOverrideKind.MEDIA_PROVIDER, "Fal Aura"),
                StudioModelOptionUi("fal-2", "Fal Flux", "Image", StudioOverrideKind.MEDIA_PROVIDER, "Fal Flux"),
            ),
    )
