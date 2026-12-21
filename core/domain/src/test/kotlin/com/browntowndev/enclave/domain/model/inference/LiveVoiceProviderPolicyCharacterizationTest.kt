package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization tests for ENC-788 slice 2.
 *
 * These pin the exact provider policy that LiveVoiceConfigureScreen hardcoded
 * before it moved into [LiveVoiceProviderPolicy]: default model IDs (including
 * the empty-string fallback for providers without one), the per-provider voice
 * lists in display order, and which providers may override the base URL.
 */
@Tag("characterization")
class LiveVoiceProviderPolicyCharacterizationTest {
    @Test
    fun `default model ids match the screen hardcoded values`() {
        assertEquals("gpt-4o-realtime-preview", LiveVoiceProviderPolicy.defaultModelId(ApiProvider.OPENAI))
        assertEquals("grok-voice-think-fast-1.0", LiveVoiceProviderPolicy.defaultModelId(ApiProvider.XAI))
        assertEquals("gemini-2.0-flash-live-001", LiveVoiceProviderPolicy.defaultModelId(ApiProvider.GOOGLE))
    }

    @Test
    fun `providers without a live voice default get a null model id`() {
        // The pre-move screen encoded "no default" as an empty string; the
        // domain contract now returns null and the UI boundary maps null to
        // the same empty string the screen displayed (Chomp review, PR #610).
        listOf(
            ApiProvider.ANTHROPIC,
            ApiProvider.OPENROUTER,
            ApiProvider.FAL,
            ApiProvider.ZAI,
            ApiProvider.DEEPSEEK,
        ).forEach { provider ->
            assertEquals(null, LiveVoiceProviderPolicy.defaultModelId(provider), "provider=$provider")
        }
    }

    @Test
    fun `voice lists are stable prebuilt instances`() {
        assertTrue(
            LiveVoiceProviderPolicy.voicesForProvider(ApiProvider.OPENAI) ===
                LiveVoiceProviderPolicy.voicesForProvider(ApiProvider.OPENAI),
        )
    }

    @Test
    fun `openai voices match the screen list in order`() {
        assertEquals(
            listOf(
                "alloy" to "Alloy",
                "ash" to "Ash",
                "ballad" to "Ballad",
                "coral" to "Coral",
                "echo" to "Echo",
                "sage" to "Sage",
                "shimmer" to "Shimmer",
                "verse" to "Verse",
            ),
            LiveVoiceProviderPolicy.voicesForProvider(ApiProvider.OPENAI).map { it.id to it.displayName },
        )
    }

    @Test
    fun `xai voices match the screen list in order`() {
        assertEquals(
            listOf(
                "eve" to "Eve",
                "ara" to "Ara",
                "rex" to "Rex",
                "sal" to "Sal",
                "leo" to "Leo",
            ),
            LiveVoiceProviderPolicy.voicesForProvider(ApiProvider.XAI).map { it.id to it.displayName },
        )
    }

    @Test
    fun `google voices match the screen list in order`() {
        assertEquals(
            listOf(
                "Puck" to "Puck",
                "Charon" to "Charon",
                "Kore" to "Kore",
                "Fenrir" to "Fenrir",
                "Aoede" to "Aoede",
            ),
            LiveVoiceProviderPolicy.voicesForProvider(ApiProvider.GOOGLE).map { it.id to it.displayName },
        )
    }

    @Test
    fun `providers without live voices get an empty voice list`() {
        listOf(
            ApiProvider.ANTHROPIC,
            ApiProvider.OPENROUTER,
            ApiProvider.FAL,
            ApiProvider.ZAI,
            ApiProvider.DEEPSEEK,
        ).forEach { provider ->
            assertTrue(LiveVoiceProviderPolicy.voicesForProvider(provider).isEmpty(), "provider=$provider")
        }
    }

    @Test
    fun `only openai and xai support a custom base url`() {
        assertTrue(LiveVoiceProviderPolicy.supportsCustomBaseUrl(ApiProvider.OPENAI))
        assertTrue(LiveVoiceProviderPolicy.supportsCustomBaseUrl(ApiProvider.XAI))
        listOf(
            ApiProvider.GOOGLE,
            ApiProvider.ANTHROPIC,
            ApiProvider.OPENROUTER,
            ApiProvider.FAL,
            ApiProvider.ZAI,
            ApiProvider.DEEPSEEK,
        ).forEach { provider ->
            assertFalse(LiveVoiceProviderPolicy.supportsCustomBaseUrl(provider), "provider=$provider")
        }
    }
}
