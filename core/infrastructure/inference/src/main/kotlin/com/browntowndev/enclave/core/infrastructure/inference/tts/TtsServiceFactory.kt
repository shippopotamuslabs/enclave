package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.StreamingTtsServicePort
import com.browntowndev.enclave.application.port.inference.TtsServiceFactoryPort
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.inference.TtsServicePort
import com.browntowndev.enclave.core.infrastructure.inference.GoogleGenAiClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.OpenAiClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.fal.FalService
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TtsServiceFactory
    @Inject
    constructor(
        private val httpClient: OkHttpClient,
        private val openAiClientProvider: OpenAiClientProviderPort,
        private val googleClientProvider: GoogleGenAiClientProviderPort,
        private val logger: LoggingPort,
        private val falService: FalService,
        private val providedTokenPort: ProvidedInferenceTokenPort,
        private val providedEndpointsPort: ProvidedEndpointsPort,
    ) : TtsServiceFactoryPort {
        override fun create(
            provider: ApiProvider,
            apiKey: String,
            baseUrl: String?,
        ): TtsServicePort =
            when (provider) {
                ApiProvider.OPENAI ->
                    OpenAiTtsService(
                        clientProvider = openAiClientProvider,
                        apiKey = apiKey,
                        baseUrl = baseUrl,
                    )
                ApiProvider.XAI ->
                    XAiTtsService(
                        httpClient = httpClient,
                        apiKey = apiKey,
                    )
                ApiProvider.GOOGLE ->
                    GoogleTtsService(
                        modelsApiProvider = {
                            // Gemini TTS models require the v1beta API version.
                            googleClientProvider.getClient(apiKey, baseUrl, apiVersion = "v1beta").models
                        },
                    )
                ApiProvider.FAL ->
                    FalTtsService(
                        falService = falService,
                        apiKey = apiKey,
                        baseUrl = baseUrl,
                    )
                // Provided (ENC-1158): no user key — the client
                // authenticates with the signed-in ID token instead.
                ApiProvider.PROVIDED -> providedTtsService()
                else -> throw IllegalArgumentException("TTS not supported for provider: $provider")
            }

        override fun createStreaming(
            provider: ApiProvider,
            apiKey: String,
            baseUrl: String?,
        ): StreamingTtsServicePort? =
            when (provider) {
                ApiProvider.OPENAI ->
                    OpenAiStreamingTtsService(
                        clientProvider = openAiClientProvider,
                        apiKey = apiKey,
                        baseUrl = baseUrl,
                        logger = logger,
                    )
                ApiProvider.XAI ->
                    XAiStreamingTtsService(
                        httpClient = httpClient,
                        apiKey = apiKey,
                        logger = logger,
                    )
                // Google TTS via Gemini GenAI SDK does not support streaming audio generation
                // with the current API surface. Falls back to batch mode.
                ApiProvider.PROVIDED -> providedTtsService()
                ApiProvider.GOOGLE,
                ApiProvider.FAL,
                -> null
                else -> null
            }

        private fun providedTtsService(): ProvidedTtsService =
            ProvidedTtsService(
                client =
                    ProvidedTtsClient(
                        tokenPort = providedTokenPort,
                        endpointPort = providedEndpointsPort,
                        okHttpClient = httpClient,
                        loggingPort = logger,
                    ),
                logger = logger,
            )
    }
