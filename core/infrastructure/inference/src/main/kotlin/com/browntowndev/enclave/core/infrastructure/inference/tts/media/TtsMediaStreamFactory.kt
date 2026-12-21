package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.application.port.media.TtsMediaStreamFactoryPort
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.media.TtsMediaStreamServicePort
import com.browntowndev.enclave.core.infrastructure.inference.tts.ProvidedTtsClient
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.infrastructure.inference.GoogleGenAiClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.OpenAiClientProviderPort
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Factory that creates [TtsMediaStreamServicePort] instances for each TTS provider.
 *
 * Each adapter opens an audio stream suitable for ExoPlayer consumption:
 * - OpenAI: MP3 audio stream from the /v1/audio/speech endpoint
 * - xAI: MP3 audio stream via WebSocket TTS with codec=mp3
 * - Google: WAV bytes from the batch synthesizeSpeech API (PCM wrapped in WAV header)
 */
@Singleton
class TtsMediaStreamFactory
    @Inject
    constructor(
        private val httpClient: OkHttpClient,
        private val openAiClientProvider: OpenAiClientProviderPort,
        private val googleClientProvider: GoogleGenAiClientProviderPort,
        @InternalTelemetryLogging private val logger: LocalLoggingPort,
        private val providedTokenPort: ProvidedInferenceTokenPort,
        private val providedEndpointsPort: ProvidedEndpointsPort,
    ) : TtsMediaStreamFactoryPort {
        override fun create(
            provider: ApiProvider,
            apiKey: String,
            baseUrl: String?,
        ): TtsMediaStreamServicePort? =
            when (provider) {
                ApiProvider.OPENAI ->
                    OpenAiMediaStreamService(
                        clientProvider = openAiClientProvider,
                        apiKey = apiKey,
                        baseUrl = baseUrl,
                        logger = logger,
                    )
                ApiProvider.XAI ->
                    XAiMediaStreamService(
                        httpClient = httpClient,
                        apiKey = apiKey,
                        logger = logger,
                    )
                ApiProvider.GOOGLE ->
                    GoogleMediaStreamService(
                        modelsApiProvider = {
                            googleClientProvider.getClient(apiKey, baseUrl, apiVersion = "v1beta").models
                        },
                        logger = logger,
                    )
                // Provided (ENC-1158): no user key — the client
                // authenticates with the signed-in ID token instead.
                ApiProvider.PROVIDED ->
                    ProvidedMediaStreamService(
                        client =
                            ProvidedTtsClient(
                                tokenPort = providedTokenPort,
                                endpointPort = providedEndpointsPort,
                                okHttpClient = httpClient,
                                loggingPort = logger,
                            ),
                        logger = logger,
                    )
                else -> null
            }
    }
