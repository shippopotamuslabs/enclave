package com.browntowndev.enclave.application.port.security

interface CryptoManagerPort {
    /**
     * Returns true when the device key is available for encrypt/decrypt,
     * creating the device key on first use.
     */
    fun isDeviceKeyAvailable(): Boolean

    /**
     * Encrypts the plaintext using the device key.
     */
    fun encrypt(
        plaintext: String,
        aad: ByteArray? = null,
    ): Result<ByteArray>

    /**
     * Encrypts the raw bytes using the device key.
     */
    fun encryptBytes(
        data: ByteArray,
        aad: ByteArray? = null,
    ): Result<ByteArray>

    /**
     * Decrypts the ciphertext using the device key.
     */
    fun decrypt(
        ciphertext: ByteArray,
        aad: ByteArray? = null,
    ): Result<String>

    /**
     * Decrypts the raw bytes using the device key.
     */
    fun decryptBytes(
        ciphertext: ByteArray,
        aad: ByteArray? = null,
    ): Result<ByteArray>

    /**
     * Encodes bytes to Base64 string.
     */
    fun encodeBase64(data: ByteArray): String
}
