package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.logging.LoggingPort
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class XAiMediaStreamServiceTest {
    private val logger: LoggingPort = FakeLoggingPort()
    private lateinit var service: XAiMediaStreamService

    @BeforeEach
    fun setUp() {
        service =
            XAiMediaStreamService(
                httpClient = OkHttpClient(),
                apiKey = "xai-test",
                logger = logger,
            )
    }

    @Test
    fun `expected MIME type is audio mpeg for MP3 codec`() {
        // xAI TTS uses codec=mp3 so the stream should report audio/mpeg
        assertEquals("audio/mpeg", service.expectedMimeType())
    }

    @Test
    fun `service uses WebSocket streaming for audio deltas`() =
        runTest {
            // Verify the service is designed to use WebSocket-based streaming
            // with codec=mp3 for direct ExoPlayer consumption
            assertTrue(service.usesWebSocketStreaming())
        }
}
