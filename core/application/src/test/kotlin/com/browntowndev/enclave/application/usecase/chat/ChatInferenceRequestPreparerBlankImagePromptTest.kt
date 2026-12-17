package com.browntowndev.enclave.application.usecase.chat

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Split out of ChatInferenceRequestPreparerTest when that file moved to
 * infrastructure:inference (ENC-978): this test calls the
 * application-internal [prepareChatPrompt], so it must stay in
 * :core:application where that internal is visible. Assertion verbatim.
 */
class ChatInferenceRequestPreparerBlankImagePromptTest {
    @Test
    fun `blank image prompt adds fallback instruction`() {
        val prompt =
            prepareChatPrompt(
                prompt = "   ",
                hasImageContext = true,
                imageHandling = ChatImageHandling.DIRECT,
            )

        assertTrue(prompt.contains("Respond helpfully based on the context"))
        assertTrue(prompt.contains("The user attached one or more images."))
    }
}
