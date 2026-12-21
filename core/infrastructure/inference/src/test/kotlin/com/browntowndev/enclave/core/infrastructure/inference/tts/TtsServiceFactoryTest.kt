package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.core.infrastructure.inference.FakeFalService
import com.browntowndev.enclave.core.infrastructure.inference.FakeGoogleGenAiClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.FakeOpenAiClientProviderPort
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TtsServiceFactoryTest {
    private val factory =
        TtsServiceFactory(
            httpClient = OkHttpClient(),
            openAiClientProvider = FakeOpenAiClientProviderPort(),
            googleClientProvider = FakeGoogleGenAiClientProviderPort(),
            logger = FakeLoggingPort(),
            falService = FakeFalService(),
            providedTtsClient =
                ProvidedTtsClient(
                    tokenPort = FakeProvidedInferenceTokenPort(),
                    endpointPort = FakeProvidedEndpointsPort(),
                    okHttpClient = OkHttpClient(),
                    loggingPort = FakeLoggingPort(),
                ),
        )

    @Test
    fun create_falProvider_returnsFalTtsService() {
        assertTrue(factory.create(ApiProvider.FAL, "key", null) is FalTtsService)
    }

    @Test
    fun create_providedProvider_returnsProvidedTtsService() {
        assertTrue(factory.create(ApiProvider.PROVIDED, "", null) is ProvidedTtsService)
    }

    @Test
    fun createStreaming_providedProvider_returnsProvidedTtsService() {
        assertTrue(factory.createStreaming(ApiProvider.PROVIDED, "", null) is ProvidedTtsService)
    }

    @Test
    fun createStreaming_falProvider_returnsNullForBatchFallback() {
        assertNull(factory.createStreaming(ApiProvider.FAL, "key", null))
    }
}
