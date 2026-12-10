package com.browntowndev.enclave.core.infrastructure.data.security

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeVaultMetadataPort
import com.browntowndev.enclave.application.usecase.security.UnlockVaultFromStoredMetadataUseCase
import com.browntowndev.enclave.application.usecase.security.UnlockVaultUseCase
import kotlinx.coroutines.test.runTest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * [CryptoManagerImpl] is pure JCE. Base64 is the RFC 4648 encoder
 * (`java.util.Base64.getEncoder`), the same bytes as `android.util.Base64.NO_WRAP`:
 * standard alphabet, padding, no line separators.
 */
@Tag("slow")
class CryptoManagerImplTest {
    private lateinit var cryptoManager: CryptoManagerImpl

    // Use a fixed salt for deterministic tests, but random for real usage
    private val testSalt = "test-salt-1234567890".toByteArray(Charsets.UTF_8)
    private val testPassword = "my-super-secret-vault-password"

    @BeforeEach
    fun setup() {
        cryptoManager = CryptoManagerImpl()
    }

    @Test
    fun `initially has no cached key`() {
        assertFalse(cryptoManager.hasCachedKey())
    }

    private fun unlockWithPassword() {
        val kek = cryptoManager.deriveKek(testPassword, testSalt).getOrThrow()
        val dek = cryptoManager.generateDek()
        val wrapped = cryptoManager.wrapDek(dek, kek).getOrThrow()
        val unwrapped = cryptoManager.unwrapDek(wrapped, kek).getOrThrow()
        cryptoManager.cacheDek(unwrapped).getOrThrow()
    }

    @Test
    fun `clearKey removes cached key`() {
        unlockWithPassword()
        assertTrue(cryptoManager.hasCachedKey())

        cryptoManager.clearKey()
        assertFalse(cryptoManager.hasCachedKey())
    }

    @Test
    fun `encrypt and decrypt cycle returns original plaintext`() {
        unlockWithPassword()

        val plaintext = "my-secret-api-key-sk-12345"
        val encryptedResult = cryptoManager.encrypt(plaintext)
        assertTrue(encryptedResult.isSuccess)

        val ciphertext = encryptedResult.getOrNull()!!

        val decryptedResult = cryptoManager.decrypt(ciphertext)
        assertTrue(decryptedResult.isSuccess)
        assertEquals(plaintext, decryptedResult.getOrNull())
    }

    @Test
    fun `encrypt fails if no key is cached`() {
        val result = cryptoManager.encrypt("plaintext")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun `decrypt fails if no key is cached`() {
        val result = cryptoManager.decrypt(ByteArray(16))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun `decrypt fails if ciphertext is corrupted`() {
        unlockWithPassword()
        val encryptedResult = cryptoManager.encrypt("plaintext")
        val ciphertext = encryptedResult.getOrNull()!!

        // Corrupt the ciphertext by flipping a bit
        ciphertext[ciphertext.size - 1] = (ciphertext[ciphertext.size - 1] + 1).toByte()

        val decryptedResult = cryptoManager.decrypt(ciphertext)
        assertTrue(decryptedResult.isFailure)
    }

    @Test
    fun `generateRandomKey returns correct size`() {
        val key = cryptoManager.generateRandomKey(32)
        assertEquals(32, key.size)
    }

    @Test
    fun `generateRandomIv returns correct size`() {
        val iv = cryptoManager.generateRandomIv(12)
        assertEquals(12, iv.size)
    }

    @Test
    fun `encryptWithKey uses provided key and iv`() {
        val key = cryptoManager.generateRandomKey(32)
        val iv = cryptoManager.generateRandomIv(12)
        val data = "test-data".toByteArray()

        val result = cryptoManager.encryptWithKey(data, key, iv)
        assertTrue(result.isSuccess)

        // We can't easily decrypt without adding decryptWithKey to the port,
        // but we can verify it doesn't crash and returns data.
        assertTrue(result.getOrNull()!!.isNotEmpty())
    }

    @Test
    fun `encryptWithKey and decryptWithKey cycle returns original plaintext`() {
        val key = cryptoManager.generateRandomKey(32)
        val iv = cryptoManager.generateRandomIv(12)
        val data = "test-data-for-cloud-generation".toByteArray()

        val encryptedResult = cryptoManager.encryptWithKey(data, key, iv)
        assertTrue(encryptedResult.isSuccess)

        val ciphertext = encryptedResult.getOrNull()!!

        val decryptedResult = cryptoManager.decryptWithKey(ciphertext, key, iv)
        assertTrue(decryptedResult.isSuccess)
        assertEquals("test-data-for-cloud-generation", String(decryptedResult.getOrNull()!!))
    }

    @Test
    fun `generateDek returns 32 bytes by default`() {
        val dek = cryptoManager.generateDek()
        assertEquals(32, dek.size)
    }

    @Test
    fun `generateDek produces different bytes on successive calls`() {
        val a = cryptoManager.generateDek()
        val b = cryptoManager.generateDek()
        assertFalse(a.contentEquals(b), "Two DEKs should not be identical")
    }

    @Test
    fun `wrapDek and unwrapDek round trip returns original DEK`() {
        val kek = cryptoManager.deriveKek(testPassword, testSalt).getOrThrow()
        val dek = cryptoManager.generateDek()

        val wrapped = cryptoManager.wrapDek(dek, kek).getOrThrow()
        val unwrapped = cryptoManager.unwrapDek(wrapped, kek).getOrThrow()

        assertArrayEquals(dek, unwrapped)
    }

    @Test
    fun `wrapDek prepends 12-byte IV before ciphertext`() {
        val kek = cryptoManager.deriveKek(testPassword, testSalt).getOrThrow()
        val dek = cryptoManager.generateDek()

        val wrapped = cryptoManager.wrapDek(dek, kek).getOrThrow()

        // ENC-356 slice D: 4 bytes WDK2 magic + 12 bytes IV + 32 bytes DEK + 16 GCM tag.
        assertEquals(4 + 12 + 32 + 16, wrapped.size)
    }

    @Test
    fun `unwrapDek with wrong KEK fails`() {
        val correctKek = cryptoManager.deriveKek(testPassword, testSalt).getOrThrow()
        val wrongKek = cryptoManager.deriveKek("different-password", testSalt).getOrThrow()
        val dek = cryptoManager.generateDek()

        val wrapped = cryptoManager.wrapDek(dek, correctKek).getOrThrow()
        val result = cryptoManager.unwrapDek(wrapped, wrongKek)

        assertTrue(result.isFailure)
    }

    @Test
    fun `unwrapDek with corrupted blob fails`() {
        val kek = cryptoManager.deriveKek(testPassword, testSalt).getOrThrow()
        val dek = cryptoManager.generateDek()
        val wrapped = cryptoManager.wrapDek(dek, kek).getOrThrow()

        wrapped[wrapped.size - 1] = (wrapped[wrapped.size - 1] + 1).toByte()

        assertTrue(cryptoManager.unwrapDek(wrapped, kek).isFailure)
    }

    @Test
    fun `cacheDek caches DEK and unlocks vault`() {
        val dek = cryptoManager.generateDek()

        val result = cryptoManager.cacheDek(dek)

        assertTrue(result.isSuccess)
        assertTrue(cryptoManager.hasCachedKey())
        assertArrayEquals(dek, cryptoManager.getCachedDek())
    }

    @Test
    fun `cacheDek then encrypt and decrypt round trips`() {
        val dek = cryptoManager.generateDek()
        cryptoManager.cacheDek(dek)

        val encrypted = cryptoManager.encrypt("dek-cycle").getOrThrow()
        val decrypted = cryptoManager.decrypt(encrypted).getOrThrow()

        assertEquals("dek-cycle", decrypted)
    }

    @Test
    fun `getCachedDek returns null when locked`() {
        assertNull(cryptoManager.getCachedDek())
    }

    @Test
    fun `clearKey wipes cached DEK`() {
        cryptoManager.cacheDek(cryptoManager.generateDek())
        assertTrue(cryptoManager.hasCachedKey())

        cryptoManager.clearKey()

        assertFalse(cryptoManager.hasCachedKey())
        assertNull(cryptoManager.getCachedDek())
    }

    @Test
    fun `deriveKek is deterministic for same password and salt`() {
        val a = cryptoManager.deriveKek(testPassword, testSalt).getOrThrow()
        val b = cryptoManager.deriveKek(testPassword, testSalt).getOrThrow()

        assertArrayEquals(a, b)
        assertEquals(32, a.size)
    }

    @Test
    fun `deriveKek differs for different passwords`() {
        val a = cryptoManager.deriveKek("password-a", testSalt).getOrThrow()
        val b = cryptoManager.deriveKek("password-b", testSalt).getOrThrow()

        assertFalse(a.contentEquals(b))
    }

    @Test
    fun `base64 NO_WRAP round trips and matches the RFC 4648 encoder`() {
        val paddingShapes =
            listOf(
                byteArrayOf(),
                byteArrayOf(0x61),
                byteArrayOf(0x61, 0x62),
                byteArrayOf(0x61, 0x62, 0x63),
            )
        val standardAlphabet = byteArrayOf(0xfb.toByte(), 0xff.toByte(), 0xbf.toByte())
        val longerThanMimeLine = ByteArray(60) { index -> (index * 3).toByte() }
        (paddingShapes + standardAlphabet + longerThanMimeLine).forEach { data ->
            val encoded = cryptoManager.encodeBase64(data)
            assertEquals(Base64.getEncoder().encodeToString(data), encoded)
            assertFalse(encoded.contains('\n') || encoded.contains('\r'))
            assertArrayEquals(data, cryptoManager.decodeBase64(encoded))
        }

        val encodedAlphabet = cryptoManager.encodeBase64(standardAlphabet)
        assertEquals("+/+/", encodedAlphabet)
        assertEquals("-_-_", Base64.getUrlEncoder().encodeToString(standardAlphabet))
        assertFalse(encodedAlphabet.contains('-') || encodedAlphabet.contains('_'))
        assertTrue(Base64.getMimeEncoder().encodeToString(longerThanMimeLine).contains('\r'))
        assertFalse(cryptoManager.encodeBase64(longerThanMimeLine).contains('\n'))
        assertFalse(cryptoManager.encodeBase64(longerThanMimeLine).contains('\r'))
    }

    // ENC-356 slice D: builds a pre_slice-D vault blob byte-for-byte the old way
    // (PBKDF2 at 100k, untagged AES-GCM wrap with no AAD) using raw JCE, independent
    // of the implementation under test.
    private fun legacyWrappedDek(
        password: String,
        salt: ByteArray,
        dek: ByteArray,
    ): ByteArray {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val kek = factory.generateSecret(PBEKeySpec(password.toCharArray(), salt, 100_000, 256)).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = ByteArray(12)
        SecureRandom().nextBytes(iv)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(dek)
        return iv + ciphertext
    }

    private fun storedMetadataUnlock(
        vaultPort: FakeVaultMetadataPort,
    ): UnlockVaultFromStoredMetadataUseCase =
        UnlockVaultFromStoredMetadataUseCase(
            unlockVaultUseCase =
                UnlockVaultUseCase(cryptoManager, FakeApiModelPort(), FakeApiKeyProvider()),
            cryptoManager = cryptoManager,
            vaultMetadataPort = vaultPort,
            cloudSyncPort = FakeCloudSyncPort(),
        )

    @Test
    fun `ENC-356 legacy 100k vault unwraps and legacy fixture bytes are independent`() {
        val salt = ByteArray(16) { 0x3C }
        val dek = ByteArray(32) { 0x42 }
        val legacyWrapped = legacyWrappedDek(testPassword, salt, dek)

        val kek100k = cryptoManager.deriveKek(testPassword, salt, 100_000).getOrThrow()
        val unwrapped = cryptoManager.unwrapDek(legacyWrapped, kek100k).getOrThrow()

        assertArrayEquals(dek, unwrapped)
        assertEquals(60, legacyWrapped.size)
    }

    @Test
    fun `ENC-356 KDF upgrade end to end legacy vault unlocks rewraps and unlocks again`() =
        runTest {
            val salt = ByteArray(16) { 0x3C }
            val dek = ByteArray(32) { 0x42 }
            val legacyWrapped = legacyWrappedDek(testPassword, salt, dek)
            val vaultPort =
                FakeVaultMetadataPort().apply {
                    this.salt = Base64.getEncoder().encodeToString(salt)
                    wrappedDek = Base64.getEncoder().encodeToString(legacyWrapped)
                }
            val useCase = storedMetadataUnlock(vaultPort)

            // First unlock: legacy parameters, then transparent rewrap at 600k.
            assertTrue(useCase(testPassword).isSuccess)
            assertTrue(dek.contentEquals(cryptoManager.getCachedDek()))
            assertTrue(vaultPort.salt!!.startsWith("v2:600000:"))
            assertFalse(vaultPort.wrappedDek == Base64.getEncoder().encodeToString(legacyWrapped))
            val sampleCiphertext = cryptoManager.encrypt("dek-protected payload").getOrThrow()
            val migratedSalt = vaultPort.salt
            val migratedWrapped = vaultPort.wrappedDek

            // Second unlock: stored 600k parameters, DEK identical, DEK data still readable.
            cryptoManager.clearKey()
            assertTrue(useCase(testPassword).isSuccess)
            assertTrue(dek.contentEquals(cryptoManager.getCachedDek()))
            assertEquals(migratedSalt, vaultPort.salt)
            assertEquals(migratedWrapped, vaultPort.wrappedDek)
            assertEquals("dek-protected payload", cryptoManager.decrypt(sampleCiphertext).getOrThrow())
        }

    @Test
    fun `ENC-356 wrong password never rewraps or corrupts legacy vault material`() =
        runTest {
            val salt = ByteArray(16) { 0x3C }
            val dek = ByteArray(32) { 0x42 }
            val legacyWrapped = legacyWrappedDek(testPassword, salt, dek)
            val legacySaltBase64 = Base64.getEncoder().encodeToString(salt)
            val legacyWrappedBase64 = Base64.getEncoder().encodeToString(legacyWrapped)
            val vaultPort =
                FakeVaultMetadataPort().apply {
                    this.salt = legacySaltBase64
                    wrappedDek = legacyWrappedBase64
                }
            val useCase = storedMetadataUnlock(vaultPort)

            assertTrue(useCase("wrong-password").isFailure)
            assertEquals(legacySaltBase64, vaultPort.salt)
            assertEquals(legacyWrappedBase64, vaultPort.wrappedDek)
            assertTrue(vaultPort.savedSalts.isEmpty())
            assertTrue(vaultPort.savedWrappedDeks.isEmpty())
            assertFalse(cryptoManager.hasCachedKey())

            // The correct password still unlocks the untouched legacy vault afterwards.
            assertTrue(useCase(testPassword).isSuccess)
            assertTrue(dek.contentEquals(cryptoManager.getCachedDek()))
        }

    @Test
    fun `deriveKek does not cache the derived key`() {
        cryptoManager.deriveKek(testPassword, testSalt).getOrThrow()

        assertFalse(cryptoManager.hasCachedKey())
        assertNotNull(cryptoManager.deriveKek(testPassword, testSalt).getOrNull())
    }
}
