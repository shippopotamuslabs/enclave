package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.application.port.media.TtsMediaStreamFactoryPort
import com.browntowndev.enclave.application.port.media.TtsMediaStreamServicePort
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsClient
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.infrastructure.inference.GoogleGenAiClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.OpenAiClientProviderPort
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Factory that creates [TtsMediaStreamServicePort] instances for each TTS provider.
 *
 * Each adapter opens an audio stream suitable for ExoPlayer consumption:
 * - OpenAI: MP3 audio stream from the /v1/audio/speech endpoint
 * - xAI / Provided: MP3 chunks piped from the speech relay (ENC-1167)
 * - Google: WAV bytes from the batch synthesizeSpeech API (PCM wrapped in WAV header)
 */
@Singleton
class TtsMediaStreamFactory
    @Inject
    constructor(
        private val openAiClientProvider: OpenAiClientProviderPort,
        private val googleClientProvider: GoogleGenAiClientProviderPort,
        @InternalTelemetryLogging private val logger: LocalLoggingPort,
        private val relayTtsClient: RelayTtsClient,
    ) : TtsMediaStreamFactoryPort {
        override fun create(
            provider: ApiProvider,
            credential: TtsCredential,
            baseUrl: String?,
        ): TtsMediaStreamServicePort? =
            when (provider) {
                ApiProvider.OPENAI ->
                    OpenAiMediaStreamService(
                        clientProvider = openAiClientProvider,
                        apiKey = deviceKey(provider, credential),
                        baseUrl = baseUrl,
                        logger = logger,
                    )
                // xAI (vaulted) and Provided TTS stream MP3 through
                // the speech relay; device-key xAI fails closed there.
                ApiProvider.XAI,
                ApiProvider.PROVIDED,
                ->
                    RelayMediaStreamService(
                        provider = provider,
                        credential = credential,
                        client = relayTtsClient,
                        logger = logger,
                    )
                ApiProvider.GOOGLE ->
                    GoogleMediaStreamService(
                        modelsApiProvider = {
                            googleClientProvider.getClient(deviceKey(provider, credential), baseUrl, apiVersion = "v1beta").models
                        },
                        logger = logger,
                    )
                else -> null
            }

        private fun deviceKey(
            provider: ApiProvider,
            credential: TtsCredential,
        ): String =
            (credential as? TtsCredential.DeviceKey)?.apiKey
                ?: throw IllegalArgumentException("TTS provider $provider requires a device key credential.")
    }
