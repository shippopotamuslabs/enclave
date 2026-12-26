package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.core.infrastructure.inference.AndroidLoggingAdapter
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelaySocketFactory
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsClient
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.StubRelaySocket
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class TtsMediaStreamFactoryTest {
    private val logger = AndroidLoggingAdapter()
    private lateinit var factory: TtsMediaStreamFactory

    @BeforeEach
    fun setUp() {
        factory =
            TtsMediaStreamFactory(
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
    fun `create returns RelayMediaStreamService for OPENAI provider`() {
        val service = factory.create(ApiProvider.OPENAI, TtsCredential.Vaulted("cred-oa"), null)
        assertTrue(service is RelayMediaStreamService)
    }

    @Test
    fun `create returns RelayMediaStreamService for XAI provider`() {
        val service = factory.create(ApiProvider.XAI, TtsCredential.Vaulted("cred-1"), null)
        assertTrue(service is RelayMediaStreamService)
    }

    @Test
    fun `create returns RelayMediaStreamService for GOOGLE provider`() {
        val service = factory.create(ApiProvider.GOOGLE, TtsCredential.Vaulted("cred-g"), null)
        assertTrue(service is RelayMediaStreamService)
    }

    @Test
    fun `create returns RelayMediaStreamService for PROVIDED provider`() {
        val service = factory.create(ApiProvider.PROVIDED, TtsCredential.Provided, null)
        assertTrue(service is RelayMediaStreamService)
    }

    @Test
    fun `create returns null for unsupported provider`() {
        assertNull(factory.create(ApiProvider.ANTHROPIC, TtsCredential.DeviceKey("key"), null))
    }

    @Test
    fun `create returns null for OPENROUTER provider`() {
        assertNull(factory.create(ApiProvider.OPENROUTER, TtsCredential.DeviceKey("key"), null))
    }
}
