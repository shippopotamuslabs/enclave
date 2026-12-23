package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class LiveVoiceProviderFilterTest {
    @Test
    @DisplayName("ENC-1168: no provider supports realtime voice after direct sessions deletion")
    fun lvProviderFilter001_noRealtimeProviders() {
        assertFalse(ApiProvider.OPENAI.supportsRealtimeVoice)
        assertFalse(ApiProvider.GOOGLE.supportsRealtimeVoice)
        assertFalse(ApiProvider.XAI.supportsRealtimeVoice)
    }

    @Test
    @DisplayName("LV-PROVIDER-FILTER-002")
    fun lvProviderFilter002_nonRealtimeProviders() {
        assertFalse(ApiProvider.ANTHROPIC.supportsRealtimeVoice)
        assertFalse(ApiProvider.OPENROUTER.supportsRealtimeVoice)
        assertFalse(ApiProvider.FAL.supportsRealtimeVoice)
    }
}
