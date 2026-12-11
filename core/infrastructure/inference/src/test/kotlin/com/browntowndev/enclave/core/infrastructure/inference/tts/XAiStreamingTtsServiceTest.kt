package com.browntowndev.enclave.core.infrastructure.inference.tts

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

/**
 * Wire-format tests for [XAiStreamingTtsService]: the production
 * [XAiStreamingTtsService.ServerMessage] / [XAiStreamingTtsService.ClientMessage]
 * classes (internal, so module tests exercise the real definitions) against the
 * JSON payloads the xAI streaming TTS protocol sends and accepts.
 */
class XAiStreamingTtsServiceTest {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    // --- ServerMessage deserialization tests ---

    @Test
    fun `ServerMessage deserialization handles audio delta with base64 audio`() {
        val audioData = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val base64Audio = Base64.getEncoder().encodeToString(audioData)
        val jsonMessage = """{"type":"audio.delta","delta":"$base64Audio"}"""

        val message =
            json.decodeFromString(
                XAiStreamingTtsService.ServerMessage.serializer(),
                jsonMessage,
            )
        assertEquals("audio.delta", message.type)
        assertEquals(base64Audio, message.delta)
    }

    @Test
    fun `ServerMessage deserialization handles audio done`() {
        val jsonMessage = """{"type":"audio.done"}"""

        val message =
            json.decodeFromString(
                XAiStreamingTtsService.ServerMessage.serializer(),
                jsonMessage,
            )
        assertEquals("audio.done", message.type)
        assertNull(message.delta)
    }

    @Test
    fun `ServerMessage deserialization handles error with message`() {
        val jsonMessage = """{"type":"error","message":"Rate limit exceeded"}"""

        val message =
            json.decodeFromString(
                XAiStreamingTtsService.ServerMessage.serializer(),
                jsonMessage,
            )
        assertEquals("error", message.type)
        assertEquals("Rate limit exceeded", message.message)
    }

    @Test
    fun `ServerMessage deserialization handles error with trace_id`() {
        val jsonMessage = """{"type":"error","message":"Internal error","trace_id":"abc-123"}"""

        val message =
            json.decodeFromString(
                XAiStreamingTtsService.ServerMessage.serializer(),
                jsonMessage,
            )
        assertEquals("error", message.type)
        assertEquals("Internal error", message.message)
        assertEquals("abc-123", message.trace_id)
    }

    @Test
    fun `ServerMessage deserialization handles unknown fields gracefully`() {
        val jsonMessage = """{"type":"audio.delta","delta":"AQID","unknown_field":"value"}"""

        // Should not throw because ignoreUnknownKeys = true
        val message =
            json.decodeFromString(
                XAiStreamingTtsService.ServerMessage.serializer(),
                jsonMessage,
            )
        assertEquals("audio.delta", message.type)
        assertEquals("AQID", message.delta)
    }

    @Test
    fun `ServerMessage deserialization handles missing delta in audio delta`() {
        val jsonMessage = """{"type":"audio.delta"}"""

        val message =
            json.decodeFromString(
                XAiStreamingTtsService.ServerMessage.serializer(),
                jsonMessage,
            )
        assertEquals("audio.delta", message.type)
        assertNull(message.delta)
    }

    @Test
    fun `ServerMessage deserialization handles unknown message type`() {
        val jsonMessage = """{"type":"unknown.type","delta":"data"}"""

        val message =
            json.decodeFromString(
                XAiStreamingTtsService.ServerMessage.serializer(),
                jsonMessage,
            )
        assertEquals("unknown.type", message.type)
    }

    // --- ClientMessage serialization tests ---

    @Test
    fun `ClientMessage serialization produces correct text delta`() {
        val clientMessage =
            XAiStreamingTtsService.ClientMessage(
                type = "text.delta",
                delta = "Hello world",
            )
        val jsonString =
            json.encodeToString(
                XAiStreamingTtsService.ClientMessage.serializer(),
                clientMessage,
            )

        assertTrue(jsonString.contains("text.delta"))
        assertTrue(jsonString.contains("Hello world"))
    }

    @Test
    fun `ClientMessage serialization produces correct text done`() {
        val clientMessage =
            XAiStreamingTtsService.ClientMessage(
                type = "text.done",
            )
        val jsonString =
            json.encodeToString(
                XAiStreamingTtsService.ClientMessage.serializer(),
                clientMessage,
            )

        assertTrue(jsonString.contains("text.done"))
    }
}
