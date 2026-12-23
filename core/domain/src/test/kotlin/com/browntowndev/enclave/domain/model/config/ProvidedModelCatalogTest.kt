package com.browntowndev.enclave.domain.model.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pins the Android mirror against `INFERENCE_CATALOG` in
 * `functions/src/inference/catalog.ts` (source of truth). A server catalog
 * change without a matching mirror update fails here first.
 */
class ProvidedModelCatalogTest {
    @Test
    fun `mirrors exactly the six server catalog model ids in order`() {
        assertEquals(
            listOf(
                "google/gemini-3-flash-preview",
                "google/gemini-3.1-pro-preview",
                "anthropic/claude-sonnet-4.5",
                "openai/gpt-5",
                "deepseek/deepseek-chat-v3.1",
                "x-ai/grok-4.20",
            ),
            ProvidedModelCatalog.models.map { it.modelId },
        )
    }

    @Test
    fun `mirrors server display names`() {
        assertEquals(
            listOf(
                "Google: Gemini 3 Flash Preview",
                "Google: Gemini 3.1 Pro Preview",
                "Anthropic: Claude Sonnet 4.5",
                "OpenAI: GPT-5",
                "DeepSeek: DeepSeek V3.1",
                "SpaceXSI: Grok 4.20",
            ),
            ProvidedModelCatalog.models.map { it.displayName },
        )
    }

    @Test
    fun `mirrors vision capability flags`() {
        assertTrue(ProvidedModelCatalog.models.single { it.modelId == "openai/gpt-5" }.isMultimodal)
        assertTrue(!ProvidedModelCatalog.models.single { it.modelId == "deepseek/deepseek-chat-v3.1" }.isMultimodal)
    }

    @Test
    fun `mirrors server context pricing and reasoning values`() {
        assertEquals(
            listOf(1048576, 1048576, 1000000, 400000, 163840, 2000000),
            ProvidedModelCatalog.models.map { it.contextLength },
        )
        assertEquals(
            listOf(0.5, 2.0, 3.0, 1.25, 0.25, 1.25),
            ProvidedModelCatalog.models.map { it.promptUsdPerMillion },
        )
        assertEquals(
            listOf(3.0, 12.0, 15.0, 10.0, 0.95, 2.5),
            ProvidedModelCatalog.models.map { it.completionUsdPerMillion },
        )
        assertEquals(
            listOf(true, true, true, true, true, true),
            ProvidedModelCatalog.models.map { it.supportsReasoning },
        )
    }

    @Test
    fun `unknown and blank ids resolve to null`() {
        assertNull(ProvidedModelCatalog.findByModelId("nope/nope"))
        assertNull(ProvidedModelCatalog.findByModelId(""))
        assertNull(ProvidedModelCatalog.findByModelId(null))
    }
}
