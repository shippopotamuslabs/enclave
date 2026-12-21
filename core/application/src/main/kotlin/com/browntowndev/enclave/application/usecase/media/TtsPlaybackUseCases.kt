package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.media.TtsMediaStream
import com.browntowndev.enclave.application.port.media.TtsMediaStreamFactoryPort
import com.browntowndev.enclave.application.port.media.TtsPlaybackRegistryPort
import com.browntowndev.enclave.application.port.media.TtsPlaybackRequest
import com.browntowndev.enclave.application.port.media.TtsPlaybackStatus
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import javax.inject.Inject

/**
 * TTS playback registry/stream entry points (ENC-523): the MediaSession
 * service and its DataSource resolve/publish/remove playback requests
 * and open provider streams through use cases, never ports directly.
 */
class ResolveTtsPlaybackRequestUseCase
    @Inject
    constructor(
        private val registry: TtsPlaybackRegistryPort,
    ) {
        operator fun invoke(requestId: String): TtsPlaybackRequest? = registry.resolve(requestId)
    }

class PublishTtsPlaybackStatusUseCase
    @Inject
    constructor(
        private val registry: TtsPlaybackRegistryPort,
    ) {
        operator fun invoke(
            requestId: String,
            status: TtsPlaybackStatus,
        ): Boolean = registry.publishStatus(requestId, status)
    }

class RemoveTtsPlaybackRequestUseCase
    @Inject
    constructor(
        private val registry: TtsPlaybackRegistryPort,
    ) {
        operator fun invoke(requestId: String): Boolean = registry.remove(requestId)
    }

class OpenTtsMediaStreamUseCase
    @Inject
    constructor(
        private val mediaStreamFactory: TtsMediaStreamFactoryPort,
        private val apiKeyProvider: ApiKeyProviderPort,
    ) {
        suspend operator fun invoke(request: TtsPlaybackRequest): TtsMediaStream {
            // Provided TTS (ENC-1158) has no user credential; the media
            // stream service authenticates with the signed-in ID token.
            val apiKey =
                if (request.provider == ApiProvider.PROVIDED) {
                    ""
                } else {
                    apiKeyProvider.getApiKey(request.credentialAlias)
                        ?: throw IllegalStateException("API key not found for credential alias: ${request.credentialAlias}")
                }
            val streamService =
                mediaStreamFactory.create(
                    provider = request.provider,
                    apiKey = apiKey,
                    baseUrl = request.baseUrl,
                ) ?: throw IllegalStateException("No TTS media stream adapter for provider: ${request.provider}")
            return streamService.openStream(
                text = request.text,
                voice = request.voiceName,
                modelId = request.modelName,
            )
        }
    }
