package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.ProvidedInferenceEndpointPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.inference.ProvidedMonthlyUsagePort
import com.browntowndev.enclave.application.port.inference.ProvidedUsageEndpointPort
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult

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

/** Fake for the Provided monthly-usage port (ENC-1155). */
class FakeProvidedMonthlyUsagePort(
    var result: ProvidedMonthlyUsageResult = ProvidedMonthlyUsageResult.SignedOut,
) : ProvidedMonthlyUsagePort {
    override suspend fun monthlyUsage(): ProvidedMonthlyUsageResult = result
}

/** Fake for the Provided usage endpoint port (ENC-1155). */
class FakeProvidedUsageEndpointPort(
    var url: String? = "https://example.test/providedUsage",
) : ProvidedUsageEndpointPort {
    override fun endpointUrl(): String? = url
}
