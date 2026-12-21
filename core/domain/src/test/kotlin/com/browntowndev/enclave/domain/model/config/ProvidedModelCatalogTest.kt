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
        assertTrue(ProvidedModelCatalog.findByModelId("openai/gpt-5")!!.isMultimodal)
        assertTrue(!ProvidedModelCatalog.findByModelId("deepseek/deepseek-chat-v3.1")!!.isMultimodal)
    }

    @Test
    fun `unknown and blank ids resolve to null`() {
        assertNull(ProvidedModelCatalog.findByModelId("nope/nope"))
        assertNull(ProvidedModelCatalog.findByModelId(""))
        assertNull(ProvidedModelCatalog.findByModelId(null))
    }
}
