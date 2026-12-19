package com.browntowndev.enclave.core.infrastructure.inference.liveVoice

import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.core.infrastructure.inference.RecordingWebSocket
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.Base64

/**
 * Characterization tests (ENC-792 slice 4) pinning the current, differing
 * wire behavior of [GeminiLiveSession] and [OpenAiRealtimeSession] before
 * their shared WebSocket scaffolding is extracted into
 * [WebSocketLiveVoiceSession]. The events() listener wiring needs a live
 * OkHttp WebSocket and is not exercised here; it is pinned indirectly by
 * the existing event-parsing tests.
 */
@Tag("characterization")
class LiveVoiceSessionCharacterizationTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val pcm = byteArrayOf(1, 2, 3, 4)
    private val pcmBase64 = Base64.getEncoder().encodeToString(pcm)

    @Test
    fun `gemini sendAudio wraps pcm in realtimeInput mediaChunks at 16000`() =
        runTest {
            val socket = RecordingWebSocket()
            geminiSession().apply { attachWebSocketForTest(socket) }.sendAudio(pcm)

            assertEquals(1, socket.sentTexts.size)
            val chunk =
                json
                    .parseToJsonElement(socket.sentTexts.single())
                    .jsonObject["realtimeInput"]!!
                    .jsonObject["mediaChunks"]!!
                    .jsonArray[0]
                    .jsonObject
            assertEquals("audio/pcm;rate=16000", chunk["mimeType"]!!.jsonPrimitive.content)
            assertEquals(pcmBase64, chunk["data"]!!.jsonPrimitive.content)
        }

    @Test
    fun `openai sendAudio appends base64 pcm to input audio buffer`() =
        runTest {
            val socket = RecordingWebSocket()
            openAiSession().apply { attachWebSocketForTest(socket) }.sendAudio(pcm)

            assertEquals(1, socket.sentTexts.size)
            val root = json.parseToJsonElement(socket.sentTexts.single()).jsonObject
            assertEquals("input_audio_buffer.append", root["type"]!!.jsonPrimitive.content)
            assertEquals(pcmBase64, root["audio"]!!.jsonPrimitive.content)
        }

    @Test
    fun `gemini commitTurn and cancelAssistantResponse send nothing`() =
        runTest {
            val socket = RecordingWebSocket()
            val session = geminiSession().apply { attachWebSocketForTest(socket) }

            session.commitTurn()
            session.cancelAssistantResponse()

            assertTrue(socket.sentTexts.isEmpty())
        }

    @Test
    fun `openai commitTurn and cancelAssistantResponse send protocol messages`() =
        runTest {
            val socket = RecordingWebSocket()
            val session = openAiSession().apply { attachWebSocketForTest(socket) }

            session.commitTurn()
            session.cancelAssistantResponse()

            assertEquals(
                listOf("""{"type":"input_audio_buffer.commit"}""", """{"type":"response.cancel"}"""),
                socket.sentTexts,
            )
        }

    @Test
    fun `both sessions close socket once and send nothing after close`() =
        runTest {
            val geminiSocket = RecordingWebSocket()
            val gemini = geminiSession().apply { attachWebSocketForTest(geminiSocket) }
            val openAiSocket = RecordingWebSocket()
            val openAi = openAiSession().apply { attachWebSocketForTest(openAiSocket) }

            gemini.close()
            openAi.close()
            gemini.sendAudio(pcm)
            openAi.sendAudio(pcm)
            gemini.sendToolResult("c1", "web_search", "{}")
            openAi.sendToolResult("c1", "web_search", "{}")

            assertEquals(1, geminiSocket.closeCount)
            assertEquals(1, openAiSocket.closeCount)
            assertTrue(geminiSocket.sentTexts.isEmpty())
            assertTrue(openAiSocket.sentTexts.isEmpty())
        }

    @Test
    fun `both sessions sendAudio without a socket is a no-op`() =
        runTest {
            geminiSession().sendAudio(pcm)
            openAiSession().sendAudio(pcm)
        }

    private fun geminiSession() =
        GeminiLiveSession(
            asset = asset(ApiProvider.GOOGLE, "Puck"),
            apiKey = "key",
        )

    private fun openAiSession() =
        OpenAiRealtimeSession(
            asset = asset(ApiProvider.OPENAI, "alloy"),
            apiKey = "key",
        )

    private fun asset(
        provider: ApiProvider,
        voice: String,
    ) = LiveVoiceProviderAsset(
        id = LiveVoiceProviderId("lv-char-1"),
        displayName = "Char Live",
        provider = provider,
        voiceName = voice,
        credentialAlias = "alias",
    )
}
