package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.StreamingTtsServicePort
import com.browntowndev.enclave.application.port.inference.TtsServiceFactoryPort
import com.browntowndev.enclave.application.port.inference.TtsServicePort
import com.browntowndev.enclave.core.infrastructure.inference.GoogleGenAiClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.OpenAiClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.fal.FalService
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsClient
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TtsServiceFactory
    @Inject
    constructor(
        private val openAiClientProvider: OpenAiClientProviderPort,
        private val googleClientProvider: GoogleGenAiClientProviderPort,
        private val logger: LoggingPort,
        private val falService: FalService,
        private val relayTtsClient: RelayTtsClient,
    ) : TtsServiceFactoryPort {
        override fun create(
            provider: ApiProvider,
            credential: TtsCredential,
            baseUrl: String?,
        ): TtsServicePort =
            when (provider) {
                ApiProvider.OPENAI ->
                    OpenAiTtsService(
                        clientProvider = openAiClientProvider,
                        apiKey = deviceKey(provider, credential),
                        baseUrl = baseUrl,
                    )
                // xAI and Provided TTS both run through the speech
                // relay (ENC-1167): vaulted xAI carries its credential
                // id, Provided is metered server-side. Device-key xAI
                // fails closed in the relay service (vault required).
                ApiProvider.XAI,
                ApiProvider.PROVIDED,
                -> relayTtsService(provider, credential)
                ApiProvider.GOOGLE ->
                    GoogleTtsService(
                        modelsApiProvider = {
                            // Gemini TTS models require the v1beta API version.
                            googleClientProvider.getClient(deviceKey(provider, credential), baseUrl, apiVersion = "v1beta").models
                        },
                    )
                ApiProvider.FAL ->
                    FalTtsService(
                        falService = falService,
                        apiKey = deviceKey(provider, credential),
                        baseUrl = baseUrl,
                    )
                else -> throw IllegalArgumentException("TTS not supported for provider: $provider")
            }

        override fun createStreaming(
            provider: ApiProvider,
            credential: TtsCredential,
            baseUrl: String?,
        ): StreamingTtsServicePort? =
            when (provider) {
                ApiProvider.OPENAI ->
                    OpenAiStreamingTtsService(
                        clientProvider = openAiClientProvider,
                        apiKey = deviceKey(provider, credential),
                        baseUrl = baseUrl,
                        logger = logger,
                    )
                ApiProvider.XAI,
                ApiProvider.PROVIDED,
                -> relayTtsService(provider, credential)
                // Google TTS via Gemini GenAI SDK does not support streaming audio generation
                // with the current API surface. Falls back to batch mode.
                ApiProvider.GOOGLE,
                ApiProvider.FAL,
                -> null
                else -> null
            }

        private fun relayTtsService(
            provider: ApiProvider,
            credential: TtsCredential,
        ): RelayTtsService =
            RelayTtsService(
                provider = provider,
                credential = credential,
                client = relayTtsClient,
                logger = logger,
            )

        private fun deviceKey(
            provider: ApiProvider,
            credential: TtsCredential,
        ): String =
            (credential as? TtsCredential.DeviceKey)?.apiKey
                ?: throw IllegalArgumentException("TTS provider $provider requires a device key credential.")
    }
