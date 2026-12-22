package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization tests for ENC-788 slice 6.
 *
 * These pin the exact provider policy the TTS form and onboarding hardcoded
 * before it moved into [TtsProviderPolicy]: the default model IDs, which
 * providers show model discovery (pre-move: `GOOGLE || FAL`), and which show
 * the optional base-URL field (pre-move: `OPENAI || FAL`), for every
 * [ApiProvider]. The pre-move `defaultTtsModelId` returned the Gemini ID for
 * every non-fal provider; both consumers only reached it behind the
 * `GOOGLE || FAL` gate, so other providers now correctly get null.
 */
@Tag("characterization")
class TtsProviderPolicyCharacterizationTest {
    @Test
    fun `default model ids match the pre-move hardcoded values`() {
        assertEquals(
            "gemini-3.1-flash-tts-preview",
            TtsProviderPolicy.defaultModelId(ApiProvider.GOOGLE),
        )
        assertEquals(
            "fal-ai/minimax/speech-02-hd",
            TtsProviderPolicy.defaultModelId(ApiProvider.FAL),
        )
    }

    @Test
    fun `providers without a tts default get a null model id`() {
        listOf(
            ApiProvider.ANTHROPIC,
            ApiProvider.OPENAI,
            ApiProvider.OPENROUTER,
            ApiProvider.XAI,
            ApiProvider.ZAI,
            ApiProvider.DEEPSEEK,
        ).forEach { provider ->
            assertEquals(null, TtsProviderPolicy.defaultModelId(provider), "provider=$provider")
        }
    }

    @Test
    fun `only google and fal support model discovery`() {
        assertTrue(TtsProviderPolicy.supportsModelDiscovery(ApiProvider.GOOGLE))
        assertTrue(TtsProviderPolicy.supportsModelDiscovery(ApiProvider.FAL))
        listOf(
            ApiProvider.ANTHROPIC,
            ApiProvider.OPENAI,
            ApiProvider.OPENROUTER,
            ApiProvider.XAI,
            ApiProvider.ZAI,
            ApiProvider.DEEPSEEK,
        ).forEach { provider ->
            assertFalse(TtsProviderPolicy.supportsModelDiscovery(provider), "provider=$provider")
        }
    }

    @Test
    fun `only openai and fal support a custom base url`() {
        assertTrue(TtsProviderPolicy.supportsCustomBaseUrl(ApiProvider.OPENAI))
        assertTrue(TtsProviderPolicy.supportsCustomBaseUrl(ApiProvider.FAL))
        listOf(
            ApiProvider.ANTHROPIC,
            ApiProvider.OPENROUTER,
            ApiProvider.XAI,
            ApiProvider.GOOGLE,
            ApiProvider.ZAI,
            ApiProvider.DEEPSEEK,
        ).forEach { provider ->
            assertFalse(TtsProviderPolicy.supportsCustomBaseUrl(provider), "provider=$provider")
        }
    }

    @Test
    fun `eligibility and default table covers every provider`() {
        val expected =
            mapOf(
                ApiProvider.ANTHROPIC to Triple<String?, Boolean, Boolean>(null, false, false),
                ApiProvider.OPENAI to Triple<String?, Boolean, Boolean>(null, false, true),
                ApiProvider.OPENROUTER to Triple<String?, Boolean, Boolean>(null, false, false),
                ApiProvider.XAI to Triple<String?, Boolean, Boolean>(null, false, false),
                ApiProvider.GOOGLE to
                    Triple<String?, Boolean, Boolean>("gemini-3.1-flash-tts-preview", true, false),
                ApiProvider.FAL to
                    Triple<String?, Boolean, Boolean>("fal-ai/minimax/speech-02-hd", true, true),
                ApiProvider.ZAI to Triple<String?, Boolean, Boolean>(null, false, false),
                ApiProvider.DEEPSEEK to Triple<String?, Boolean, Boolean>(null, false, false),
                // ENC-1158: Provided has no BYOK TTS policy row (no discovery,
                // no custom base URL, no editor default model).
                ApiProvider.PROVIDED to Triple<String?, Boolean, Boolean>(null, false, false),
            )
        assertEquals(ApiProvider.entries.toSet(), expected.keys)
        expected.forEach { (provider, table) ->
            val (defaultModelId, supportsDiscovery, supportsBaseUrl) = table
            assertEquals(defaultModelId, TtsProviderPolicy.defaultModelId(provider), "default provider=$provider")
            assertEquals(
                supportsDiscovery,
                TtsProviderPolicy.supportsModelDiscovery(provider),
                "discovery provider=$provider",
            )
            assertEquals(
                supportsBaseUrl,
                TtsProviderPolicy.supportsCustomBaseUrl(provider),
                "baseUrl provider=$provider",
            )
        }
    }
}
