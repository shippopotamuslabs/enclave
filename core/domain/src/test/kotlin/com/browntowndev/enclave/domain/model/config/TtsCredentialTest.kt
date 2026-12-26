package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TtsCredentialTest {
    @Test
    fun `isCloudTtsRelayProvider matches only relay-backed cloud TTS providers`() {
        val expected = setOf(ApiProvider.PROVIDED, ApiProvider.XAI, ApiProvider.OPENAI, ApiProvider.GOOGLE)
        val actual = ApiProvider.entries.filter { it.isCloudTtsRelayProvider }.toSet()
        assertEquals(expected, actual)
    }

    @Test
    fun `isRelayBoundTts is true for Provided regardless of alias`() {
        assertTrue(isRelayBoundTts(ApiProvider.PROVIDED, ""))
    }

    @Test
    fun `isRelayBoundTts is true for vaulted relay TTS providers`() {
        assertTrue(isRelayBoundTts(ApiProvider.XAI, "vaulted:cred-1"))
        assertTrue(isRelayBoundTts(ApiProvider.OPENAI, "vaulted:cred-2"))
        assertTrue(isRelayBoundTts(ApiProvider.GOOGLE, "vaulted:cred-3"))
    }

    @Test
    fun `isRelayBoundTts is false for unvaulted aliases and unsupported providers`() {
        assertFalse(isRelayBoundTts(ApiProvider.OPENAI, "alias-1"))
        assertFalse(isRelayBoundTts(ApiProvider.GOOGLE, ""))
        assertFalse(isRelayBoundTts(ApiProvider.FAL, "vaulted:cred-fal"))
        assertFalse(isRelayBoundTts(ApiProvider.ANTHROPIC, "vaulted:cred-anth"))
        assertFalse(isRelayBoundTts(ApiProvider.OPENROUTER, "vaulted:cred-or"))
    }
}
