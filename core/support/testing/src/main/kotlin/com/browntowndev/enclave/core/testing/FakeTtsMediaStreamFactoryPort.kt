package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.media.TtsMediaStreamFactoryPort
import com.browntowndev.enclave.application.port.media.TtsMediaStreamServicePort
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/** Configurable [TtsMediaStreamFactoryPort] fake (ENC-266). */
class FakeTtsMediaStreamFactoryPort : TtsMediaStreamFactoryPort {
    var service: TtsMediaStreamServicePort? = null
    val createCalls = mutableListOf<Triple<ApiProvider, String, String?>>()

    override fun create(
        provider: ApiProvider,
        apiKey: String,
        baseUrl: String?,
    ): TtsMediaStreamServicePort? {
        createCalls += Triple(provider, apiKey, baseUrl)
        return service
    }
}
