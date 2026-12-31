package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.security.CryptoManagerPort

/**
 * In-memory [CryptoManagerPort] fake (ENC-28). Base64 behavior matches the
 * real manager; encryption is identity-shaped (results are test-controlled vars),
 * because these tests assert vault/session orchestration, not cryptography.
 */
class FakeCryptoManagerPort : CryptoManagerPort {
    var isDeviceKeyAvailableValue: Boolean = false
    var encodeBase64CallCount = 0

    var encryptResult: Result<ByteArray> = Result.success(ByteArray(0))
    var decryptResult: Result<String> = Result.success("")
    val decryptCalls = mutableListOf<Pair<ByteArray, ByteArray?>>()

    /** Optional shared event log for cross-collaborator ordering assertions. */
    var events: MutableList<String>? = null

    override fun isDeviceKeyAvailable(): Boolean = isDeviceKeyAvailableValue

    /** Every (plaintext, aad) pair passed to [encrypt], in call order (ENC-28). */
    val encryptCalls = mutableListOf<Pair<String, ByteArray?>>()

    override fun encrypt(plaintext: String, aad: ByteArray?): Result<ByteArray> {
        encryptCalls += plaintext to aad
        return encryptResult
    }

    /** Every [encryptBytes] input, in call order (ENC-28). */
    val encryptBytesCalls = mutableListOf<ByteArray>()

    override fun encryptBytes(data: ByteArray, aad: ByteArray?): Result<ByteArray> {
        encryptBytesCalls += data
        return Result.success(data)
    }

    override fun decrypt(ciphertext: ByteArray, aad: ByteArray?): Result<String> {
        decryptCalls += ciphertext to aad
        return decryptResult
    }

    /** When set, [decryptBytes] returns it instead of the identity result (ENC-28). */
    var decryptBytesResult: Result<ByteArray>? = null

    /** Every [decryptBytes] input pair, in call order (ENC-28). */
    val decryptBytesCalls = mutableListOf<Pair<ByteArray, ByteArray?>>()

    override fun decryptBytes(ciphertext: ByteArray, aad: ByteArray?): Result<ByteArray> {
        decryptBytesCalls += ciphertext to aad
        return decryptBytesResult ?: Result.success(ciphertext)
    }

    override fun encodeBase64(data: ByteArray): String {
        encodeBase64CallCount++
        return java.util.Base64.getEncoder().encodeToString(data)
    }

}
