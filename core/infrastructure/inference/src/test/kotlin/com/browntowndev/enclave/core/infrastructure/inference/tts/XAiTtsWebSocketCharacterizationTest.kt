package com.browntowndev.enclave.core.infrastructure.inference.tts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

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
            XAiTtsWebSocket.buildUrl(voice = "ara", codec = "pcm"),
        )
    }

    @Test
    fun `media variant URL is mp3 with bit rate after sample rate`() {
        assertEquals(
            "wss://api.x.ai/v1/tts?language=auto&voice=ara&codec=mp3" +
                "&sample_rate=24000&bit_rate=128000&optimize_streaming_latency=1",
            XAiTtsWebSocket.buildUrl(voice = "ara", codec = "mp3", bitRate = 128_000),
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

}
