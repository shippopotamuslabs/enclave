package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.security.BiometricCipherHandle
import com.browntowndev.enclave.application.port.security.BiometricCipherPort

/**
 * In-memory [BiometricCipherPort] fake (ENC-1025). Handles are opaque tokens
 * in these tests; store/decrypt outcomes are test-controlled vars recorded
 * for state-based assertions.
 */
class FakeBiometricCipherPort : BiometricCipherPort {
    var encryptCipherHandle: BiometricCipherHandle? = null
    var decryptCipherHandle: BiometricCipherHandle? = null
    var storeResult: Result<Unit> = Result.success(Unit)
    var decryptResult: ByteArray? = null
    val encryptKeyCalls = mutableListOf<String>()
    val decryptKeyCalls = mutableListOf<String>()
    val storeBytesCalls = mutableListOf<Triple<String, ByteArray, BiometricCipherHandle>>()
    val decryptCalls = mutableListOf<Pair<String, BiometricCipherHandle>>()

    override fun getEncryptCipher(key: String): BiometricCipherHandle? {
        encryptKeyCalls += key
        return encryptCipherHandle
    }

    override fun getDecryptCipher(key: String): BiometricCipherHandle? {
        decryptKeyCalls += key
        return decryptCipherHandle
    }

    override suspend fun storeSecureBytesWithCipher(
        key: String,
        value: ByteArray,
        cipherHandle: BiometricCipherHandle,
    ): Result<Unit> {
        storeBytesCalls += Triple(key, value, cipherHandle)
        return storeResult
    }

    override fun decryptBytesWithCipher(
        key: String,
        cipherHandle: BiometricCipherHandle,
    ): ByteArray? {
        decryptCalls += key to cipherHandle
        return decryptResult
    }
}
