package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.core.infrastructure.inference.AndroidLoggingAdapter
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelaySocketFactory
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsClient
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.StubRelaySocket
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.core.infrastructure.inference.FakeGoogleGenAiClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.FakeOpenAiClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.GoogleGenAiClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.OpenAiClientProviderPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class TtsMediaStreamFactoryTest {
    private val openAiClientProvider: OpenAiClientProviderPort = FakeOpenAiClientProviderPort()
    private val googleClientProvider: GoogleGenAiClientProviderPort = FakeGoogleGenAiClientProviderPort()
    private val logger: AndroidLoggingAdapter =
        AndroidLoggingAdapter()
    private lateinit var factory: TtsMediaStreamFactory

    @BeforeEach
    fun setUp() {
        factory =
            TtsMediaStreamFactory(
                openAiClientProvider = openAiClientProvider,
                googleClientProvider = googleClientProvider,
                logger = logger,
                relayTtsClient =
                    RelayTtsClient(
                        tokenPort = FakeProvidedInferenceTokenPort(),
                        logger = FakeLoggingPort(),
                        socketFactory =
                            RelaySocketFactory { _, listener ->
                                StubRelaySocket().also { it.listener = listener }
                            },
                    ),
            )
    }

    @Test
    fun `create returns service for OPENAI provider`() {
        val service = factory.create(ApiProvider.OPENAI, TtsCredential.DeviceKey("sk-test"), null)
        assertNotNull(service)
        assertTrue(service is OpenAiMediaStreamService)
    }

    @Test
    fun `create returns service for XAI provider`() {
        val service = factory.create(ApiProvider.XAI, TtsCredential.Vaulted("cred-1"), null)
        assertNotNull(service)
        assertTrue(service is RelayMediaStreamService)
    }

    @Test
    fun `create returns service for GOOGLE provider`() {
        val service = factory.create(ApiProvider.GOOGLE, TtsCredential.DeviceKey("google-test"), null)
        assertNotNull(service)
        assertTrue(service is GoogleMediaStreamService)
    }

    @Test
    fun `create returns service for PROVIDED provider`() {
        val service = factory.create(ApiProvider.PROVIDED, TtsCredential.Provided, null)
        assertNotNull(service)
        assertTrue(service is RelayMediaStreamService)
    }

    @Test
    fun `create returns null for unsupported provider`() {
        val service = factory.create(ApiProvider.ANTHROPIC, TtsCredential.DeviceKey("key"), null)
        assertNull(service)
    }

    @Test
    fun `create returns null for OPENROUTER provider`() {
        val service = factory.create(ApiProvider.OPENROUTER, TtsCredential.DeviceKey("key"), null)
        assertNull(service)
    }
}
