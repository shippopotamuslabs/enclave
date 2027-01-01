package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import kotlinx.coroutines.test.TestResult
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

private enum class StudioEmptyStateScene {
    UNCONFIGURED_EMPTY_GALLERY,
    UNCONFIGURED_INPUT_DOCK,
    UNCONFIGURED_POPULATED_GALLERY,
}

@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class StudioUnconfiguredEmptyStateTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun unconfiguredImageState_rendersEmptyStateDisabledDockAndPreservesGallery(): TestResult =
        runComposeUiTest {
            var scene by mutableStateOf(StudioEmptyStateScene.UNCONFIGURED_EMPTY_GALLERY)
            var emptySettingsOpened = false
            var dockSettingsOpened = false
            val populatedGallery =
                listOf(
                    StudioGalleryGroup(
                        prompt = "mountain sunrise",
                        mediaItems =
                            listOf(
                                StudioMediaUi(
                                    id = "asset-1",
                                    localUri = "file:///missing.jpg",
                                    prompt = "mountain sunrise",
                                    mediaType = AlbumMediaTypeUi.IMAGE,
                                    createdAt = 1L,
                                ),
                            ),
                    ),
                )

            setContent {
                EnclaveTheme {
                    when (scene) {
                        StudioEmptyStateScene.UNCONFIGURED_EMPTY_GALLERY ->
                            StudioGalleryPane(
                                groupedGallery = emptyList(),
                                selectedIds = emptySet(),
                                isGenerating = false,
                                activeGenerationPrompt = null,
                                generationPlaceholderCount = 0,
                                listState = rememberLazyListState(),
                                topPadding = 0.dp,
                                isImageGenerationConfigured = false,
                                onNavigateToSettings = { emptySettingsOpened = true },
                                onMediaClick = {},
                                onMediaLongClick = {},
                            )
                        StudioEmptyStateScene.UNCONFIGURED_INPUT_DOCK ->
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
                                        onNavigateToSettings = { dockSettingsOpened = true },
                                    ),
                            )
                        StudioEmptyStateScene.UNCONFIGURED_POPULATED_GALLERY ->
                            StudioGalleryPane(
                                groupedGallery = populatedGallery,
                                selectedIds = emptySet(),
                                isGenerating = false,
                                activeGenerationPrompt = null,
                                generationPlaceholderCount = 0,
                                listState = rememberLazyListState(),
                                topPadding = 0.dp,
                                isImageGenerationConfigured = false,
                                onNavigateToSettings = {},
                                onMediaClick = {},
                                onMediaLongClick = {},
                            )
                    }
                }
            }

            onNodeWithText(STUDIO_IMAGE_UNCONFIGURED_TITLE).assertIsDisplayed()
            onNodeWithText(STUDIO_IMAGE_UNCONFIGURED_BODY).assertIsDisplayed()
            onNodeWithText(STUDIO_IMAGE_UNCONFIGURED_CTA).performClick()
            assertTrue(emptySettingsOpened)

            scene = StudioEmptyStateScene.UNCONFIGURED_INPUT_DOCK
            waitForIdle()
            onNodeWithText(STUDIO_IMAGE_UNCONFIGURED_DOCK_HINT).assertIsDisplayed()
            onNodeWithContentDescription("Voice input").assertIsNotEnabled()
            onNodeWithContentDescription(STUDIO_IMAGE_UNCONFIGURED_CTA).performClick()
            assertTrue(dockSettingsOpened)

            scene = StudioEmptyStateScene.UNCONFIGURED_POPULATED_GALLERY
            waitForIdle()
            onAllNodesWithText("mountain sunrise").onFirst().assertIsDisplayed()
            onAllNodesWithText(STUDIO_IMAGE_UNCONFIGURED_TITLE).assertCountEquals(0)
        }
}
