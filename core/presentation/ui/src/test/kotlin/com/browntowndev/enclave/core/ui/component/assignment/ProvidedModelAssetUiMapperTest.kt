package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProvidedModelAssetUiMapperTest {
    @Test
    fun `allProvidersDown flows from roster model to asset ui`() {
        val down =
            ProvidedRosterModel(
                modelId = "meta-llama/llama-3.3-70b-instruct",
                displayName = "Meta Llama: Llama 3.3 70B Instruct",
                isMultimodal = false,
                contextLength = 131072,
                promptUsdPerMillion = 0.59,
                completionUsdPerMillion = 0.79,
                supportsReasoning = false,
                allProvidersDown = true,
            )
        val healthy = down.copy(modelId = "openai/gpt-5", displayName = "OpenAI: GPT-5", allProvidersDown = false)

        assertTrue(down.toUi().allProvidersDown)
        assertFalse(healthy.toUi().allProvidersDown)
    }

    @Test
    fun `direct construction defaults allProvidersDown to false`() {
        val asset = ProvidedModelAssetUi(modelId = "openai/gpt-5", displayName = "OpenAI: GPT-5")

        assertFalse(asset.allProvidersDown)
    }
}
