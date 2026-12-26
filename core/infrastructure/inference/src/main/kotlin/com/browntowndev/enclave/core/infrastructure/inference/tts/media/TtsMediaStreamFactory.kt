package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.application.port.media.TtsMediaStreamFactoryPort
import com.browntowndev.enclave.application.port.media.TtsMediaStreamServicePort
import com.browntowndev.enclave.core.infrastructure.inference.tts.relay.RelayTtsClient
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.config.isCloudTtsRelayProvider
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import javax.inject.Inject
import javax.inject.Singleton

/** Routes all cloud TTS media streams through the single speech relay. */
@Singleton
class TtsMediaStreamFactory
    @Inject
    constructor(
        @InternalTelemetryLogging private val logger: LocalLoggingPort,
        private val relayTtsClient: RelayTtsClient,
    ) : TtsMediaStreamFactoryPort {
        override fun create(
            provider: ApiProvider,
            credential: TtsCredential,
            baseUrl: String?,
        ): TtsMediaStreamServicePort? =
            if (provider.isCloudTtsRelayProvider) {
                RelayMediaStreamService(
                    provider = provider,
                    credential = credential,
                    client = relayTtsClient,
                    logger = logger,
                )
            } else {
                null
            }
    }
