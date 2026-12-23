package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/**
 * Factory for creating [TtsServicePort] and [StreamingTtsServicePort] instances.
 */
interface TtsServiceFactoryPort {
    /**
     * Creates a [TtsServicePort] for the given [provider].
     *
     * @param provider The API provider.
     * @param credential The single resolved credential: a device key
     *   for direct providers, Provided/Vaulted for relay-bound ones.
     * @param baseUrl Optional base URL override.
     * @return A [TtsServicePort] implementation.
     */
    fun create(
        provider: ApiProvider,
        credential: TtsCredential,
        baseUrl: String? = null,
    ): TtsServicePort

    /**
     * Creates a [StreamingTtsServicePort] for the given [provider] if streaming is supported.
     *
     * Streaming TTS provides lower latency by returning audio chunks as they are generated,
     * rather than waiting for the complete audio file.
     *
     * @param provider The API provider.
     * @param credential The single resolved credential: a device key
     *   for direct providers, Provided/Vaulted for relay-bound ones.
     * @param baseUrl Optional base URL override.
     * @return A [StreamingTtsServicePort] implementation, or null if the provider does not support streaming.
     */
    fun createStreaming(
        provider: ApiProvider,
        credential: TtsCredential,
        baseUrl: String? = null,
    ): StreamingTtsServicePort?
}
