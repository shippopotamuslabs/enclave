package com.browntowndev.enclave.core.infrastructure.inference.liveVoice

import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class LiveVoiceUrlSecurityTest {
    @Test
    fun `gemini live converts https baseUrl to wss and disables redirects`() {
        val session =
            GeminiLiveSession(
                asset = asset(provider = ApiProvider.GOOGLE, baseUrl = "https://custom.googleapis.com/"),
                apiKey = "goog-key",
            )

        assertEquals(
            "wss://custom.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?model=gemini-2.0-flash-live-001",
            session.buildGeminiLiveWebSocketUrl(),
        )
        assertFalse(session.httpClientForTest().followRedirects)
        assertFalse(session.httpClientForTest().followSslRedirects)
    }

    @Test
    fun `gemini live rejects non-https and embedded credential baseUrls`() {
        listOf(
            "http://custom.googleapis.com",
            "ws://custom.googleapis.com",
            "https://user:pass@generativelanguage.googleapis.com",
        ).forEach { badUrl ->
            val session =
                GeminiLiveSession(
                    asset = asset(provider = ApiProvider.GOOGLE, baseUrl = badUrl),
                    apiKey = "goog-key",
                )
            assertThrows(IllegalArgumentException::class.java) {
                session.buildGeminiLiveWebSocketUrl()
            }
        }
    }

    @Test
    fun `openai realtime converts https baseUrl to wss and disables redirects`() {
        val session =
            OpenAiRealtimeSession(
                asset = asset(provider = ApiProvider.OPENAI, baseUrl = "https://proxy.example.com/v1/"),
                apiKey = "openai-key",
            )

        assertEquals(
            "wss://proxy.example.com/v1/realtime?model=gpt-4o-realtime-preview",
            session.buildRealtimeWebSocketUrl(),
        )
        assertFalse(session.httpClientForTest().followRedirects)
        assertFalse(session.httpClientForTest().followSslRedirects)
    }

    @Test
    fun `openai realtime rejects non-https and embedded credential baseUrls`() {
        listOf(
            "http://api.openai.com/v1",
            "ws://api.openai.com/v1",
            "https://user:pass@api.openai.com/v1",
        ).forEach { badUrl ->
            val session =
                OpenAiRealtimeSession(
                    asset = asset(provider = ApiProvider.OPENAI, baseUrl = badUrl),
                    apiKey = "openai-key",
                )
            assertThrows(IllegalArgumentException::class.java) {
                session.buildRealtimeWebSocketUrl()
            }
        }
    }

    private fun asset(
        provider: ApiProvider,
        baseUrl: String?,
    ) = LiveVoiceProviderAsset(
        id = LiveVoiceProviderId("lv-sec-1"),
        displayName = "Test Live",
        provider = provider,
        voiceName = "Puck",
        credentialAlias = "alias",
        baseUrl = baseUrl,
    )
}
