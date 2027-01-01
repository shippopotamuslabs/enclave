package com.browntowndev.enclave.feature.studio

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-1251: semantic interaction test for the Studio trailing action. Prompt
 * text during generation is not sendable content in Studio, so the trailing
 * action stays on Stop (which toggles generation) instead of flipping to Send.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class StudioInputDockTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `prompt text during generation stays on Stop and clicks it`() {
        var generateClicks = 0

        composeExtension.setContent {
            EnclaveTheme {
                StudioInputDock(
                    state =
                        StudioDockState(
                            prompt = "a cat",
                            speechState = StudioSpeechStateUi.Idle,
                            mediaType = StudioMediaTypeUi.IMAGE,
                            referenceImageUri = null,
                            referenceMediaType = null,
                            isGenerating = true,
                            isContinualGenerationActive = false,
                            hasImageEditModel = true,
                            hasImageToVideoModel = false,
                            isImageGenerationConfigured = true,
                        ),
                    callbacks =
                        StudioDockCallbacks(
                            onPromptChange = {},
                            onReferenceImageClick = {},
                            onClearReferenceImage = {},
                            onMicClick = {},
                            onGenerateClick = { generateClicks++ },
                            onNavigateToSettings = {},
                        ),
                )
            }
        }

        composeExtension.onNodeWithContentDescription("Stop").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Send").assertDoesNotExist()
        composeExtension.onNodeWithContentDescription("Stop").performClick()

        assertEquals(1, generateClicks)
    }
}
