package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.ProvidedInferenceEndpointPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort

/** Fake for the Provided inference token port (ENC-1148). */
class FakeProvidedInferenceTokenPort(var token: String? = "test-id-token") : ProvidedInferenceTokenPort {
    override suspend fun idToken(): String? = token
}

/** Fake for the Provided inference endpoint port (ENC-1148). */
class FakeProvidedInferenceEndpointPort(
    var url: String? = "https://example.test/inferenceProxy",
) : ProvidedInferenceEndpointPort {
    override fun endpointUrl(): String? = url
}
