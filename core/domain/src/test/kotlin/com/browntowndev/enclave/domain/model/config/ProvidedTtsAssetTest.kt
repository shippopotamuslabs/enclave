package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.TtsVoices
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProvidedTtsAssetTest {
    @Test
    fun `synthetic asset carries no credential and defaults to the xAI voice set`() {
        val asset = ProvidedTtsAsset.asset

        assertEquals(ApiProvider.PROVIDED, asset.provider)
        assertEquals("", asset.credentialAlias)
        assertNull(asset.modelName)
        assertEquals(null, asset.baseUrl)
        assertEquals(ProvidedTtsAsset.DEFAULT_VOICE, asset.voiceName)
        assertTrue(TtsVoices.getVoicesForProvider(ApiProvider.PROVIDED).any { it.id == asset.voiceName })
        assertEquals(TtsVoices.xAiVoices, TtsVoices.getVoicesForProvider(ApiProvider.PROVIDED))
    }

    @Test
    fun `provided is not a BYOK editor provider and identity checks are exact`() {
        // The BYOK TTS form filters on supportsMediaGeneration; Provided
        // must stay out of it (selection happens via the synthetic asset).
        assertFalse(ApiProvider.PROVIDED.supportsMediaGeneration)
        assertFalse(ApiProvider.PROVIDED.supportsChat)
        assertTrue(ProvidedTtsAsset.isProvidedTts(ProvidedTtsAsset.ID))
        assertFalse(ProvidedTtsAsset.isProvidedTts(TtsProviderId("some-byok-tts")))
        assertFalse(ProvidedTtsAsset.isProvidedTts(null as TtsProviderId?))
    }
}
