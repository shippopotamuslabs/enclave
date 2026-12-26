package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelaySocketFactory
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsClient
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsService
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.StubRelaySocket
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TtsServiceFactoryTest {
    private val relayTtsClient =
        RelayTtsClient(
            tokenPort = FakeProvidedInferenceTokenPort(),
            logger = FakeLoggingPort(),
            socketFactory =
                RelaySocketFactory { _, listener ->
                    StubRelaySocket().also { it.listener = listener }
                },
        )

    private val factory =
        TtsServiceFactory(
            logger = FakeLoggingPort(),
            relayTtsClient = relayTtsClient,
        )

    @Test
    fun create_falProvider_throwsUnsupported() {
        assertThrows(IllegalArgumentException::class.java) {
            factory.create(ApiProvider.FAL, TtsCredential.DeviceKey("key"), null)
        }
    }

    @Test
    fun create_providedProvider_returnsRelayTtsService() {
        assertTrue(factory.create(ApiProvider.PROVIDED, TtsCredential.Provided, null) is RelayTtsService)
    }

    @Test
    fun create_xaiProvider_returnsRelayTtsService() {
        assertTrue(factory.create(ApiProvider.XAI, TtsCredential.Vaulted("cred-1"), null) is RelayTtsService)
    }

    @Test
    fun create_openaiProvider_returnsRelayTtsService() {
        assertTrue(factory.create(ApiProvider.OPENAI, TtsCredential.Vaulted("cred-2"), null) is RelayTtsService)
    }

    @Test
    fun create_googleProvider_returnsRelayTtsService() {
        assertTrue(factory.create(ApiProvider.GOOGLE, TtsCredential.Vaulted("cred-3"), null) is RelayTtsService)
    }

    @Test
    fun createStreaming_providedProvider_returnsRelayTtsService() {
        assertTrue(factory.createStreaming(ApiProvider.PROVIDED, TtsCredential.Provided, null) is RelayTtsService)
    }

    @Test
    fun createStreaming_xaiProvider_returnsRelayTtsService() {
        assertTrue(factory.createStreaming(ApiProvider.XAI, TtsCredential.Vaulted("cred-1"), null) is RelayTtsService)
    }

    @Test
    fun createStreaming_openaiProvider_returnsRelayTtsService() {
        assertTrue(factory.createStreaming(ApiProvider.OPENAI, TtsCredential.Vaulted("cred-2"), null) is RelayTtsService)
    }

    @Test
    fun createStreaming_googleProvider_returnsRelayTtsService() {
        assertTrue(factory.createStreaming(ApiProvider.GOOGLE, TtsCredential.Vaulted("cred-3"), null) is RelayTtsService)
    }

    @Test
    fun createStreaming_falProvider_returnsNull() {
        assertNull(factory.createStreaming(ApiProvider.FAL, TtsCredential.DeviceKey("key"), null))
    }
}
