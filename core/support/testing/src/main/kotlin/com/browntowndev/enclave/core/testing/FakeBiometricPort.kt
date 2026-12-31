package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.security.BiometricPort

/** In-memory [BiometricPort] fake (ENC-28). */
class FakeBiometricPort : BiometricPort {
    val clearSecureValueCalls = mutableListOf<String>()
    var clearSecureValueFailure: Throwable? = null

    override fun clearSecureValue(key: String) {
        clearSecureValueCalls += key
        clearSecureValueFailure?.let { throw it }
    }
}
