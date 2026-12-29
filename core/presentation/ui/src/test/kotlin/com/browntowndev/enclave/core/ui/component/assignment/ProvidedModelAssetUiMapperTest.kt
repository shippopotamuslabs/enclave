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

    @Test
    fun `requiresDataCollection flows from roster model to asset ui`() {
        val flagged =
            ProvidedRosterModel(
                modelId = "nvidia/nemotron-3.5-lightning:free",
                displayName = "NVIDIA: Nemotron 3.5 Lightning (free)",
                isMultimodal = false,
                contextLength = 1000000,
                promptUsdPerMillion = 0.0,
                completionUsdPerMillion = 0.0,
                supportsReasoning = false,
                requiresDataCollection = true,
            )
        val unflagged = flagged.copy(modelId = "openai/gpt-5", displayName = "OpenAI: GPT-5", requiresDataCollection = false)

        assertTrue(flagged.toUi().requiresDataCollection)
        assertFalse(unflagged.toUi().requiresDataCollection)
    }

    @Test
    fun `direct construction defaults requiresDataCollection to false`() {
        val asset = ProvidedModelAssetUi(modelId = "openai/gpt-5", displayName = "OpenAI: GPT-5")

        assertFalse(asset.requiresDataCollection)
    }
}
