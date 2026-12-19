package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.Base64

/**
 * Characterization tests (ENC-792) pinning the divergent xAI TTS variants:
 * codec=pcm with no bit_rate versus codec=mp3 with bit_rate=128000. Both
 * exact URL shapes and the exact client framing JSON are pinned here.
 */
@Tag("characterization")
class XAiTtsWebSocketCharacterizationTest {
    @Test
    fun `streaming variant URL is pcm with no bit rate`() {
        assertEquals(
            "wss://api.x.ai/v1/tts?language=auto&voice=ara&codec=pcm" +
                "&sample_rate=24000&optimize_streaming_latency=1",
            XAiTtsWebSocket.buildUrl(voice = "ara", codec = XAiTtsCodec.Pcm),
        )
    }

    @Test
    fun `media variant URL is mp3 with bit rate after sample rate`() {
        assertEquals(
            "wss://api.x.ai/v1/tts?language=auto&voice=ara&codec=mp3" +
                "&sample_rate=24000&bit_rate=128000&optimize_streaming_latency=1",
            XAiTtsWebSocket.buildUrl(voice = "ara", codec = XAiTtsCodec.Mp3(bitRate = 128_000)),
        )
    }

    @Test
    fun `text delta framing JSON is exact`() {
        assertEquals(
            """{"type":"text.delta","delta":"Hello world"}""",
            XAiTtsWebSocket.textDeltaMessage("Hello world"),
        )
    }

    @Test
    fun `text done framing JSON encodes the null delta default`() {
        assertEquals(
            """{"type":"text.done","delta":null}""",
            XAiTtsWebSocket.textDoneMessage(),
        )
    }


    // --- Shared listener skeleton dispatch (ENC-792) ---

    private class StubWebSocket : WebSocket {
        var closeCode: Int? = null
        var closeReason: String? = null

        override fun request(): Request = Request.Builder().url("https://example.com").build()

        override fun queueSize(): Long = 0

        override fun send(text: String): Boolean = true

        override fun send(bytes: ByteString): Boolean = true

        override fun close(
            code: Int,
            reason: String?,
        ): Boolean {
            closeCode = code
            closeReason = reason
            return true
        }

        override fun cancel() = Unit
    }

    private fun recordingListener(
        logger: FakeLoggingPort,
        audio: MutableList<ByteArray>,
        events: MutableList<String>,
    ) = XAiTtsWebSocket.createListener(
        tag = "TestTag",
        logger = logger,
        onAudioBytes = { audio += it },
        onDone = { events += "done:${it.trace_id}" },
        onError = { events += "error:${it.message}" },
        onParseError = { events += "parse:${it.javaClass.simpleName}" },
        onUnknownMessage = { events += "unknown:${it.type}" },
    )

    @Test
    fun `listener decodes audio delta and dispatches done and error`() {
        val logger = FakeLoggingPort()
        val audio = mutableListOf<ByteArray>()
        val events = mutableListOf<String>()
        val listener = recordingListener(logger, audio, events)
        val socket = StubWebSocket()
        val payload = byteArrayOf(0x01, 0x02, 0x03)
        val encoded = Base64.getEncoder().encodeToString(payload)

        listener.onMessage(socket, """{"type":"audio.delta","delta":"$encoded"}""")
        listener.onMessage(socket, """{"type":"audio.done","trace_id":"t-1"}""")
        listener.onMessage(socket, """{"type":"error","message":"boom"}""")

        assertEquals(1, audio.size)
        assertArrayEquals(payload, audio[0])
        assertEquals(listOf("done:t-1", "error:boom"), events)
    }

    @Test
    fun `listener drops invalid base64 delta and logs instead of failing`() {
        val logger = FakeLoggingPort()
        val audio = mutableListOf<ByteArray>()
        val events = mutableListOf<String>()
        val listener = recordingListener(logger, audio, events)

        listener.onMessage(StubWebSocket(), """{"type":"audio.delta","delta":"!!!not-base64!!!"}""")

        assertTrue(audio.isEmpty())
        assertTrue(events.isEmpty())
        assertEquals(listOf("Failed to decode base64 audio"), logger.errorCalls.map { it.message })
    }

    @Test
    fun `listener routes malformed JSON to parse error and unknown types to unknown`() {
        val logger = FakeLoggingPort()
        val audio = mutableListOf<ByteArray>()
        val events = mutableListOf<String>()
        val listener = recordingListener(logger, audio, events)
        val socket = StubWebSocket()

        listener.onMessage(socket, "not json")
        listener.onMessage(socket, """{"type":"something.else"}""")

        assertEquals(2, events.size)
        assertTrue(events[0].startsWith("parse:"))
        assertEquals("unknown:something.else", events[1])
        assertEquals(listOf("Failed to parse server message"), logger.errorCalls.map { it.message })
    }

    @Test
    fun `listener closes the socket on closing`() {
        val logger = FakeLoggingPort()
        val listener = recordingListener(logger, mutableListOf(), mutableListOf())
        val socket = StubWebSocket()

        listener.onClosing(socket, 1001, "going away")

        assertEquals(1001, socket.closeCode)
        assertEquals("going away", socket.closeReason)
    }
}
