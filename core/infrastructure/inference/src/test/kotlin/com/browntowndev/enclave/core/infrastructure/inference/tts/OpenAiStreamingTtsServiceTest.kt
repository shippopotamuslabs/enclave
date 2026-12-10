@file:Suppress("ForbiddenMockKInTests") // OpenAIClient is a third-party SDK type (com.openai); MockK is used only for it.

package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.inference.TtsAudioChunk
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.infrastructure.inference.FakeOpenAiClientProviderPort
import com.openai.client.OpenAIClient
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OpenAiStreamingTtsServiceTest {
    private val mockClientProvider = FakeOpenAiClientProviderPort()
    private val mockLogger: LoggingPort = FakeLoggingPort()
    private val mockOpenAiClient: OpenAIClient = mockk()
    private lateinit var service: OpenAiStreamingTtsService

    @BeforeEach
    fun setUp() {
        mockClientProvider.client = mockOpenAiClient
        service =
            OpenAiStreamingTtsService(
                clientProvider = mockClientProvider,
                apiKey = "test-api-key",
                baseUrl = null,
                logger = mockLogger,
            )
    }


    @Test
    fun `synthesizeSpeechStreaming handles client creation failure gracefully`() =
        runTest {
            mockClientProvider.failure = RuntimeException("Client creation failed")

            val chunks = mutableListOf<TtsAudioChunk>()
            service.synthesizeSpeechStreaming("Hello", "alloy", null).collect { chunks += it }

            // A client-creation failure surfaces as exactly one Error chunk.
            assertEquals(1, chunks.size)
            val error = chunks.single() as TtsAudioChunk.Error
            assertEquals("TTS request failed: Client creation failed", error.message)
        }

    @Test
    fun `synthesizeSpeechStreaming passes correct parameters to client provider`() =
        runTest {
            service.synthesizeSpeechStreaming("Hello", "nova", "tts-1").collect {}

            val request = mockClientProvider.getClientRequests.single()
            assertEquals("test-api-key", request.apiKey)
            assertEquals(null, request.baseUrl)
        }

    @Test
    fun `synthesizeSpeechStreaming passes custom baseUrl`() =
        runTest {
            val customService =
                OpenAiStreamingTtsService(
                    clientProvider = mockClientProvider,
                    apiKey = "key",
                    baseUrl = "https://custom.openai.api.com/v1",
                    logger = mockLogger,
                )

            customService.synthesizeSpeechStreaming("Hello", "alloy", null).collect {}

            val request = mockClientProvider.getClientRequests.single()
            assertEquals("key", request.apiKey)
            assertEquals("https://custom.openai.api.com/v1", request.baseUrl)
        }






}
