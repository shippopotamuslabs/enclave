package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.media.TtsMediaStreamFactoryPort
import com.browntowndev.enclave.application.port.media.TtsMediaStreamServicePort
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/** Configurable [TtsMediaStreamFactoryPort] fake (ENC-266). */
class FakeTtsMediaStreamFactoryPort : TtsMediaStreamFactoryPort {
    data class CreateCall(
        val provider: ApiProvider,
        val credential: TtsCredential,
        val baseUrl: String?,
    )

    var service: TtsMediaStreamServicePort? = null
    val createCalls = mutableListOf<CreateCall>()

    override fun create(
        provider: ApiProvider,
        credential: TtsCredential,
        baseUrl: String?,
    ): TtsMediaStreamServicePort? {
        createCalls += CreateCall(provider, credential, baseUrl)
        return service
    }
}
