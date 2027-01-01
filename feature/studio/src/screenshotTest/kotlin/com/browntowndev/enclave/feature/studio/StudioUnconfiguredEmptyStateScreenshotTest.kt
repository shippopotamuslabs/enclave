package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@PreviewTest
@Preview(name = "StudioUnconfigured Tonal Light", showBackground = true)
@Composable
fun StudioUnconfiguredTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        StudioUnconfiguredEmptyStateScene()
    }
}

@PreviewTest
@Preview(name = "StudioUnconfigured Tonal Dark", showBackground = true)
@Composable
fun StudioUnconfiguredTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        StudioUnconfiguredEmptyStateScene()
    }
}

@Composable
private fun StudioUnconfiguredEmptyStateScene() {
    EnclaveGlassHost {
        Box(modifier = Modifier.width(360.dp).height(640.dp)) {
            EnclaveTabScaffold(
                topBar = {
                    StudioTopBar(
                        selectedCount = 0,
                        mediaType = StudioMediaTypeUi.IMAGE,
                        activeModelDisplayName = null,
                        isSettingsOpen = false,
                        onMediaTypeClick = {},
                        onClearSelection = {},
                        onSaveClick = {},
                        onShareClick = {},
                        onNavigateToHistory = {},
                        onNavigateToLibrary = {},
                    )
                },
                overlayTopBar = true,
                horizontalPadding = 0.dp,
                bottomBar = {
                    StudioInputDock(
                        state =
                            StudioDockState(
                                prompt = "",
                                speechState = StudioSpeechStateUi.Idle,
                                mediaType = StudioMediaTypeUi.IMAGE,
                                referenceImageUri = null,
                                referenceMediaType = null,
                                isGenerating = false,
                                isContinualGenerationActive = false,
                                hasImageEditModel = false,
                                hasImageToVideoModel = false,
                                isImageGenerationConfigured = false,
                            ),
                        callbacks =
                            StudioDockCallbacks(
                                onPromptChange = {},
                                onReferenceImageClick = {},
                                onClearReferenceImage = {},
                                onMicClick = {},
                                onGenerateClick = {},
                                onNavigateToSettings = {},
                            ),
                    )
                },
            ) { chrome ->
                StudioGalleryPane(
                    groupedGallery = emptyList(),
                    selectedIds = emptySet(),
                    isGenerating = false,
                    activeGenerationPrompt = null,
                    generationPlaceholderCount = 0,
                    listState = rememberLazyListState(),
                    topPadding = chrome.top,
                    isImageGenerationConfigured = false,
                    onNavigateToSettings = {},
                    onMediaClick = {},
                    onMediaLongClick = {},
                )
            }
        }
    }
}
