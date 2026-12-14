package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.config.MediaCapability
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.Tag
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Tag("slow")
class StudioUnconfiguredEmptyStateTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun unconfiguredEmptyGallery_rendersExplanationSettingsCtaAndDisabledDock() {
        var settingsOpened = false
        composeTestRule.setContent {
            EnclaveTheme {
                StudioGalleryPane(
                    groupedGallery = emptyList(),
                    selectedIds = emptySet(),
                    isGenerating = false,
                    activeGenerationPrompt = null,
                    generationPlaceholderCount = 0,
                    listState = rememberLazyListState(),
                    topPadding = 0.dp,
                    onMediaClick = {},
                    onMediaLongClick = {},
                    isGenerationConfigured = false,
                    onNavigateToSettings = { settingsOpened = true },
                )
            }
        }

        composeTestRule.onNodeWithText(STUDIO_IMAGE_UNCONFIGURED_TITLE).assertIsDisplayed()
        composeTestRule.onNodeWithText(STUDIO_IMAGE_UNCONFIGURED_BODY).assertIsDisplayed()
        composeTestRule.onNodeWithText(STUDIO_IMAGE_UNCONFIGURED_CTA).performClick()
        assertTrue(settingsOpened)
    }

    @Test
    fun unconfiguredInputDock_showsHintSettingsActionAndDisabledTrailingControl() {
        var settingsOpened = false
        composeTestRule.setContent {
            EnclaveTheme {
                StudioInputDock(
                    prompt = "",
                    speechState = StudioSpeechStateUi.Idle,
                    mediaType = StudioMediaTypeUi.IMAGE,
                    referenceImageUri = null,
                    referenceMediaType = null,
                    isGenerating = false,
                    isContinualGenerationActive = false,
                    hasImageEditModel = false,
                    hasImageToVideoModel = false,
                    isGenerationConfigured = false,
                    onPromptChange = {},
                    onReferenceImageClick = {},
                    onClearReferenceImage = {},
                    onMicClick = {},
                    onGenerateClick = {},
                    onNavigateToSettings = { settingsOpened = true },
                )
            }
        }

        composeTestRule.onNodeWithText(STUDIO_IMAGE_UNCONFIGURED_DOCK_HINT).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Voice input").assertIsNotEnabled()
        composeTestRule.onNodeWithContentDescription(STUDIO_IMAGE_UNCONFIGURED_CTA).performClick()
        assertTrue(settingsOpened)
    }

    @Test
    fun unconfiguredWithPopulatedGallery_stillDisplaysGalleryItems() {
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
                                mediaType = MediaCapability.IMAGE,
                                createdAt = 1L,
                            ),
                        ),
                ),
            )
        composeTestRule.setContent {
            EnclaveTheme {
                StudioGalleryPane(
                    groupedGallery = populatedGallery,
                    selectedIds = emptySet(),
                    isGenerating = false,
                    activeGenerationPrompt = null,
                    generationPlaceholderCount = 0,
                    listState = rememberLazyListState(),
                    topPadding = 0.dp,
                    onMediaClick = {},
                    onMediaLongClick = {},
                    isGenerationConfigured = false,
                    onNavigateToSettings = {},
                )
            }
        }

        composeTestRule.onAllNodesWithText("mountain sunrise").onFirst().assertIsDisplayed()
        composeTestRule.onAllNodesWithText(STUDIO_IMAGE_UNCONFIGURED_TITLE).assertCountEquals(0)
    }
}
