package com.browntowndev.enclave.application.port.security

/**
 * Opaque handle to a biometric-bound cipher.
 *
 * The infrastructure implementation creates and initializes the live cipher
 * (encrypt or decrypt mode, fixed before the prompt) and stores it in
 * [cipherToken]. Application and presentation code carry the handle without
 * seeing the cipher type: infrastructure unwraps it privately for
 * `doFinal`, and `BiometricPromptHelper` is the single unwrap point that
 * hands the cipher to `BiometricPrompt.CryptoObject` at the prompt call site.
 */
data class BiometricCipherHandle(
    val cipherToken: Any,
)

/**
 * Hardware-backed biometric cipher operations for the vault DEK.
 *
 * Ciphers cross this boundary only as [BiometricCipherHandle] values through
 * the UI layer (BiometricPrompt `CryptoObject`), while the value-based
 * [BiometricPort] API cannot carry them. Implemented by the
 * AndroidKeyStore-backed biometric manager in `:core:infrastructure:data`.
 */
interface BiometricCipherPort {
    /** Creates a fresh encrypt cipher bound to the keystore key for [key], or null on failure. */
    fun getEncryptCipher(key: String): BiometricCipherHandle?

    /** Creates a decrypt cipher for the blob stored under [key], or null if absent/unusable. */
    fun getDecryptCipher(key: String): BiometricCipherHandle?

    /** Encrypts [value] with the cipher behind [cipherHandle] and persists it under [key]. */
    suspend fun storeSecureBytesWithCipher(
        key: String,
        value: ByteArray,
        cipherHandle: BiometricCipherHandle,
    ): Result<Unit>

    /** Decrypts the blob stored under [key] with the cipher behind [cipherHandle], or null on failure. */
    fun decryptBytesWithCipher(
        key: String,
        cipherHandle: BiometricCipherHandle,
    ): ByteArray?
}
