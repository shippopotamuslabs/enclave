package com.browntowndev.enclave.feature.studio.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.studio.StudioCapablePresetsUi
import com.browntowndev.enclave.feature.studio.StudioImageSettingsUi
import com.browntowndev.enclave.feature.studio.StudioMediaTypeUi
import com.browntowndev.enclave.feature.studio.StudioUiState

@Preview(showBackground = true, name = "Studio Options - Image (Light)", heightDp = 920)
@Composable
fun PreviewStudioOptionsImage() {
    val state =
        StudioUiState(
            mediaType = StudioMediaTypeUi.IMAGE,
            templates = previewImageTemplates,
            selectedTemplateId = "1",
            settings = StudioImageSettingsUi(),
            capabilities = previewStudioCapabilities,
            continualMode = false,
            resolvedModelTypeLabel = "Image Generation",
        )
    EnclaveTheme(darkTheme = false) {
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

@Preview(showBackground = true, name = "Studio Options - Image (Dark)", heightDp = 920)
@Composable
fun PreviewStudioOptionsImageDark() {
    val state =
        StudioUiState(
            mediaType = StudioMediaTypeUi.IMAGE,
            templates = previewImageTemplates,
            selectedTemplateId = "1",
            settings = StudioImageSettingsUi(),
            capabilities = previewStudioCapabilities,
            continualMode = false,
            resolvedModelTypeLabel = "Image Generation",
        )
    EnclaveTheme(darkTheme = true) {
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

@Preview(showBackground = true, name = "Studio Options - Music", heightDp = 520)
@Composable
fun PreviewStudioOptionsMusic() {
    val state =
        StudioUiState(
            mediaType = StudioMediaTypeUi.MUSIC,
        )
    EnclaveTheme {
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

@Preview(showBackground = true, name = "Studio Options - Model Picker", heightDp = 920)
@Composable
fun PreviewStudioOptionsModelPicker() {
    val state =
        StudioUiState(
            mediaType = StudioMediaTypeUi.IMAGE,
            isModelPickerVisible = true,
            selectedModelIdInPicker = "fal-2",
            modelPickerAssets = previewPickerAssets,
            activeModelDisplayName = "Default Image",
            resolvedModelTypeLabel = "Image Generation",
        )
    EnclaveTheme {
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

@Preview(showBackground = true, name = "Studio Options - Empty Catalog", heightDp = 760)
@Composable
fun PreviewStudioOptionsEmptyCatalog() {
    val state =
        StudioUiState(
            mediaType = StudioMediaTypeUi.IMAGE,
            isModelPickerVisible = true,
            selectedModelIdInPicker = null,
            modelPickerAssets = StudioCapablePresetsUi.EMPTY,
            resolvedModelTypeLabel = "Image Generation",
        )
    EnclaveTheme {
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
