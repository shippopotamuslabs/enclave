package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.application.port.inference.StreamingTtsServicePort
import com.browntowndev.enclave.application.port.inference.TtsServiceFactoryPort
import com.browntowndev.enclave.application.port.inference.TtsServicePort
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsClient
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsService
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import javax.inject.Inject
import javax.inject.Singleton

/** Routes all cloud TTS providers through the single speech relay. */
@Singleton
class TtsServiceFactory
    @Inject
    constructor(
        private val logger: LoggingPort,
        private val relayTtsClient: RelayTtsClient,
    ) : TtsServiceFactoryPort {
        override fun create(
            provider: ApiProvider,
            credential: TtsCredential,
            baseUrl: String?,
        ): TtsServicePort =
            when (provider) {
                ApiProvider.OPENAI,
                ApiProvider.GOOGLE,
                ApiProvider.XAI,
                ApiProvider.PROVIDED,
                -> relayTtsService(provider, credential)
                else -> throw IllegalArgumentException("TTS not supported for provider: $provider")
            }

        override fun createStreaming(
            provider: ApiProvider,
            credential: TtsCredential,
            baseUrl: String?,
        ): StreamingTtsServicePort? =
            when (provider) {
                ApiProvider.OPENAI,
                ApiProvider.GOOGLE,
                ApiProvider.XAI,
                ApiProvider.PROVIDED,
                -> relayTtsService(provider, credential)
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
    }
