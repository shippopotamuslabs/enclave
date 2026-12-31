package com.browntowndev.enclave.core.infrastructure.data.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/** Supplies the non-extractable device key. Tests inject a software fake (ENC-1363). */
interface DeviceKeyProvider {
    fun getOrCreateKey(): SecretKey

    fun evict()
}

/**
 * AndroidKeyStore-backed [DeviceKeyProvider]: generates the AES-256 device key on first use
 * and returns the stored key afterwards. The key needs no user authentication (ENC-1363).
 */
@Singleton
class AndroidKeyStoreDeviceKeyProvider @Inject constructor() : DeviceKeyProvider {
    private val keyStore by lazy { KeyStore.getInstance(KEYSTORE).apply { load(null) } }

    @Volatile
    private var cachedSecretKey: SecretKey? = null

    private val lock = Any()

    override fun getOrCreateKey(): SecretKey =
        cachedSecretKey ?: synchronized(lock) {
            cachedSecretKey ?: loadOrGenerateKey().also { cachedSecretKey = it }
        }

    override fun evict() {
        synchronized(lock) { cachedSecretKey = null }
    }

    private fun loadOrGenerateKey(): SecretKey {
        (keyStore.getEntry(DEVICE_KEY, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        val spec =
            KeyGenParameterSpec
                .Builder(
                    DEVICE_KEY,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE)
                // Caller supplies per-message SecureRandom IVs (iv||ct layout), so Keystore must not require randomized encryption (it rejects caller IVs otherwise).
                .setRandomizedEncryptionRequired(false)
                .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_SIZE = 256
        const val DEVICE_KEY = "enclave_device_key_v1"
    }
}

/**
 * ENC-1363: [CryptoManagerPort] backed by the AndroidKeyStore device key, replacing the
 * password vault for the local store. Encrypt/decrypt keep the `iv (12) || ct+tag` layout
 * of `CryptoManagerImpl`, so the PCENC/PCEM envelopes are unchanged. The password-path
 * methods ([deriveKek], [wrapDek], [unwrapDek]) fail closed until ENC-1364 deletes them.
 */
// ENC-1363 (TooManyFunctions, 20 functions): Port contract: the method set is the interface surface.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
@Singleton
class DeviceKeyCryptoManager
    @Inject
    constructor(
        private val keyProvider: DeviceKeyProvider,
    ) : CryptoManagerPort {
        private val _isVaultUnlocked = MutableStateFlow(true)
        override val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

        private fun deviceKey(): SecretKey = keyProvider.getOrCreateKey()

        private fun <T> withDeviceKeyRetry(block: (SecretKey) -> T): Result<T> =
            try {
                Result.success(block(deviceKey()))
            } catch (e: Exception) {
                try {
                    keyProvider.evict()
                    Result.success(block(deviceKey()))
                } catch (retryError: Exception) {
                    if (retryError !== e) retryError.addSuppressed(e)
                    Result.failure(retryError)
                }
            }

        private fun <T> failClosed(): Result<T> =
            Result.failure(
                IllegalStateException(
                    "Password vault is disabled in device-key mode (ENC-1363); " +
                        "the password KDF path is deleted in ENC-1364.",
                ),
            )

        override fun deriveKek(password: String, salt: ByteArray, iterations: Int): Result<ByteArray> = failClosed()

        override fun generateDek(size: Int): ByteArray = generateRandomKey(size)

        override fun wrapDek(dek: ByteArray, kek: ByteArray): Result<ByteArray> = failClosed()

        override fun unwrapDek(wrapped: ByteArray, kek: ByteArray): Result<ByteArray> = failClosed()

        /** Ignores [dek] by design: never fall back to a caller-supplied software DEK. */
        override fun cacheDek(dek: ByteArray): Result<Unit> = Result.success(Unit)

        /** Always null: the device key is non-extractable and lives only in AndroidKeyStore. */
        override fun getCachedDek(): ByteArray? = null

        /** No-op: the device key stays in AndroidKeyStore; there is no session key to clear. */
        override fun clearKey() = Unit

        override fun hasCachedKey(): Boolean =
            try {
                keyProvider.getOrCreateKey()
                true
            } catch (_: Exception) {
                false
            }

        override fun encrypt(plaintext: String, aad: ByteArray?): Result<ByteArray> =
            encryptBytes(plaintext.toByteArray(Charsets.UTF_8), aad)

        override fun encryptBytes(data: ByteArray, aad: ByteArray?): Result<ByteArray> =
            withDeviceKeyRetry { key ->
                val cipher = Cipher.getInstance(TRANSFORMATION)
                val iv = ByteArray(IV_LENGTH)
                SecureRandom().nextBytes(iv)
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH, iv))
                if (aad != null) cipher.updateAAD(aad)
                val ciphertext = cipher.doFinal(data)
                val result = ByteArray(IV_LENGTH + ciphertext.size)
                System.arraycopy(iv, 0, result, 0, IV_LENGTH)
                System.arraycopy(ciphertext, 0, result, IV_LENGTH, ciphertext.size)
                result
            }

        override fun decrypt(ciphertext: ByteArray, aad: ByteArray?): Result<String> =
            decryptBytes(ciphertext, aad).map { String(it, Charsets.UTF_8) }

        override fun decryptBytes(ciphertext: ByteArray, aad: ByteArray?): Result<ByteArray> {
            if (ciphertext.size < IV_LENGTH) {
                return Result.failure(IllegalArgumentException("Ciphertext too short"))
            }
            return withDeviceKeyRetry { key ->
                val cipher = Cipher.getInstance(TRANSFORMATION)
                val iv = ByteArray(IV_LENGTH)
                System.arraycopy(ciphertext, 0, iv, 0, IV_LENGTH)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH, iv))
                if (aad != null) cipher.updateAAD(aad)
                cipher.doFinal(ciphertext, IV_LENGTH, ciphertext.size - IV_LENGTH)
            }
        }

        override fun generateSalt(): ByteArray {
            val salt = ByteArray(SALT_LENGTH)
            SecureRandom().nextBytes(salt)
            return salt
        }

        override fun encodeBase64(data: ByteArray): String = Base64.getEncoder().encodeToString(data)

        override fun decodeBase64(base64: String): ByteArray = Base64.getDecoder().decode(base64)

        override fun generateRandomKey(size: Int): ByteArray {
            val key = ByteArray(size)
            SecureRandom().nextBytes(key)
            return key
        }

        override fun generateRandomIv(size: Int): ByteArray {
            val iv = ByteArray(size)
            SecureRandom().nextBytes(iv)
            return iv
        }

        override fun encryptWithKey(data: ByteArray, key: ByteArray, iv: ByteArray): Result<ByteArray> =
            try {
                val secretKey = SecretKeySpec(key, "AES")
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_LENGTH, iv))
                Result.success(cipher.doFinal(data))
            } catch (e: Exception) {
                Result.failure(e)
            }

        override fun decryptWithKey(ciphertext: ByteArray, key: ByteArray, iv: ByteArray): Result<ByteArray> =
            try {
                val secretKey = SecretKeySpec(key, "AES")
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_LENGTH, iv))
                Result.success(cipher.doFinal(ciphertext))
            } catch (e: Exception) {
                Result.failure(e)
            }

        override fun hmacSha256(key: ByteArray, data: ByteArray): Result<ByteArray> =
            try {
                val mac = Mac.getInstance("HmacSHA256")
                mac.init(SecretKeySpec(key, "HmacSHA256"))
                Result.success(mac.doFinal(data))
            } catch (e: Exception) {
                Result.failure(e)
            }

        private companion object {
            const val TRANSFORMATION = "AES/GCM/NoPadding"
            const val IV_LENGTH = 12 // 96 bits recommended for GCM
            const val TAG_LENGTH = 128
            const val SALT_LENGTH = 16
        }
    }
