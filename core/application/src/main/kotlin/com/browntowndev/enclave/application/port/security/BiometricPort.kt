package com.browntowndev.enclave.application.port.security

/**
 * Port for clearing hardware-backed biometric storage.
 *
 * Authentication and secure-value storage stay in the UI layer; the only
 * operation application code needs is clearing a stored value on account
 * teardown.
 */
interface BiometricPort {
    /**
     * Clears a secure value.
     */
    fun clearSecureValue(key: String)
}
