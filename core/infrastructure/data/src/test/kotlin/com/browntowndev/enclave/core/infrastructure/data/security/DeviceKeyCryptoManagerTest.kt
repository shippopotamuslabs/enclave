package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.application.media.EncryptedMediaFileCipher
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * ENC-1363 slice 3a: the device-key manager under a software [DeviceKeyProvider] fake.
 * The AndroidKeyStore provider itself needs a device, so only its contract (a [SecretKey]
 * in, AES-GCM out) is exercised here.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [35])
class DeviceKeyCryptoManagerTest {
    private class FakeDeviceKeyProvider(
        private val keys: List<SecretKey> =
            listOf(SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")),
    ) : DeviceKeyProvider {
        var fetchCount = 0
            private set

        private var cachedKey: SecretKey? = null
        private var keyIndex = 0

        override fun getOrCreateKey(): SecretKey {
            fetchCount++
            cachedKey?.let { return it }
            val key = keys[keyIndex.coerceAtMost(keys.lastIndex)]
            if (keyIndex < keys.lastIndex) keyIndex++
            cachedKey = key
            return key
        }

        override fun evict() {
            cachedKey = null
        }
    }

    private class ThrowingDeviceKeyProvider : DeviceKeyProvider {
        override fun getOrCreateKey(): SecretKey = throw IllegalStateException("keystore unavailable")

        override fun evict() = Unit
    }

    private val manager = DeviceKeyCryptoManager(FakeDeviceKeyProvider())
    private val aad = "device-key-test".toByteArray(Charsets.UTF_8)

    @Test
    fun `encrypt and decrypt string round-trips with AAD`() {
        val ciphertext = manager.encrypt("secret-value", aad).getOrThrow()
        assertEquals("secret-value", manager.decrypt(ciphertext, aad).getOrThrow())
    }

    @Test
    fun `encryptBytes and decryptBytes round-trip with AAD`() {
        val data = byteArrayOf(1, 2, 3, 4, 5)
        val ciphertext = manager.encryptBytes(data, aad).getOrThrow()
        assertArrayEquals(data, manager.decryptBytes(ciphertext, aad).getOrThrow())
    }

    @Test
    fun `decrypt with wrong AAD fails`() {
        val ciphertext = manager.encrypt("secret-value", aad).getOrThrow()
        val result = manager.decrypt(ciphertext, "other-aad".toByteArray(Charsets.UTF_8))
        assertTrue(result.isFailure)
    }

    @Test
    fun `decrypt tampered ciphertext fails`() {
        val ciphertext = manager.encrypt("secret-value", aad).getOrThrow()
        ciphertext[ciphertext.lastIndex] = (ciphertext[ciphertext.lastIndex] + 1).toByte()
        assertTrue(manager.decrypt(ciphertext, aad).isFailure)
    }

    @Test
    fun `isDeviceKeyAvailable reports the available device key`() {
        assertTrue(manager.isDeviceKeyAvailable())
        val ciphertext = manager.encrypt("still-device-key", aad).getOrThrow()
        assertEquals("still-device-key", manager.decrypt(ciphertext, aad).getOrThrow())
    }

    @Test
    fun `PCENC envelope round-trips and service reports unlocked`() {
        val service = CryptoAtRestEncryptionService(manager)
        val stored = service.encryptString("hello", aad)
        assertTrue(stored.startsWith(CryptoAtRestEncryptionService.ENVELOPE_PREFIX))
        assertTrue(service.isEncrypted(stored))
        assertTrue(service.isUnlocked())
        assertEquals("hello", service.decryptString(stored, aad))
    }

    @Test
    fun `PCEM cipher encrypts and decryptStored round-trips`() {
        val cipher = EncryptedMediaFileCipher(manager)
        val plaintext = "fake-png-payload".toByteArray(Charsets.UTF_8)
        val stored = cipher.encrypt(plaintext).getOrThrow()
        assertTrue(cipher.isEncrypted(stored))
        val read = cipher.decryptStored(stored)
        assertTrue(read is MediaFileReadResult.Ok)
        read as MediaFileReadResult.Ok
        assertFalse(read.wasLegacyPlaintext)
        assertArrayEquals(plaintext, read.bytes)
    }

    @Test
    fun `encrypt returns failure when provider throws`() {
        val failing = DeviceKeyCryptoManager(ThrowingDeviceKeyProvider())
        val result = failing.encrypt("secret-value", aad)
        assertTrue(result.isFailure)
        assertFalse(failing.isDeviceKeyAvailable())
    }

    @Test
    fun `encrypt evicts and retries once after transient key failure`() {
        val provider =
            FakeDeviceKeyProvider(
                listOf(
                    SecretKeySpec(ByteArray(3), "AES"),
                    SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES"),
                ),
            )
        val retryingManager = DeviceKeyCryptoManager(provider)
        val ciphertext = retryingManager.encryptBytes("secret-value".toByteArray(Charsets.UTF_8), aad)
        assertTrue(ciphertext.isSuccess)
        assertEquals(2, provider.fetchCount)
        assertEquals(
            "secret-value",
            retryingManager.decrypt(ciphertext.getOrThrow(), aad).getOrThrow(),
        )
    }


    // ENC-1389: the shared legacy-fallback helpers are deleted; the bound
    // AAD is the only cloud-boundary decrypt, so pre-AAD null-AAD ciphertext
    // fails closed under a bound AAD and only decrypts under null AAD.
    @Test
    fun `legacy null-AAD ciphertext fails under bound AAD and decrypts under null`() {
        val softwareManager = DeviceKeyCryptoManager(SoftwareDeviceKeyProvider())
        val legacyCiphertext = softwareManager.encrypt("legacy-secret", null).getOrThrow()
        assertTrue(softwareManager.decrypt(legacyCiphertext, aad).isFailure)
        assertEquals(
            "legacy-secret",
            softwareManager.decrypt(legacyCiphertext, null).getOrThrow(),
        )

        val legacyBytes = byteArrayOf(9, 8, 7, 6)
        val legacyBytesCiphertext = softwareManager.encryptBytes(legacyBytes, null).getOrThrow()
        assertTrue(softwareManager.decryptBytes(legacyBytesCiphertext, aad).isFailure)
        assertArrayEquals(
            legacyBytes,
            softwareManager.decryptBytes(legacyBytesCiphertext, null).getOrThrow(),
        )
    }

    @Test
    fun `AAD-bound ciphertext fails under null and wrong AAD`() {
        val softwareManager = DeviceKeyCryptoManager(SoftwareDeviceKeyProvider())
        val wrongAad = "other-aad".toByteArray(Charsets.UTF_8)
        val ciphertext = softwareManager.encrypt("secret-value", aad).getOrThrow()
        assertTrue(softwareManager.decrypt(ciphertext, null).isFailure)
        assertTrue(softwareManager.decrypt(ciphertext, wrongAad).isFailure)
        assertEquals("secret-value", softwareManager.decrypt(ciphertext, aad).getOrThrow())

        val bytesCiphertext = softwareManager.encryptBytes(byteArrayOf(1, 2, 3), aad).getOrThrow()
        assertTrue(softwareManager.decryptBytes(bytesCiphertext, null).isFailure)
        assertTrue(softwareManager.decryptBytes(bytesCiphertext, wrongAad).isFailure)
        assertArrayEquals(byteArrayOf(1, 2, 3), softwareManager.decryptBytes(bytesCiphertext, aad).getOrThrow())
    }
}
