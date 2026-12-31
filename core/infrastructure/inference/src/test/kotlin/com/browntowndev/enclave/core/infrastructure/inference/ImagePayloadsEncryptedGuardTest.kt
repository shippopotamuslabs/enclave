package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.application.media.EncryptedMediaFileCipher
import com.browntowndev.enclave.domain.model.media.EncryptedMediaFileFormat
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.MessageDigest

/**
 * ENC-356 slice C/F4: encrypted-at-rest chat images must reach cloud mappers as
 * decrypted plaintext (never ciphertext), and must fail closed when no
 * decryptor is wired or the vault is locked/corrupt.
 */
class ImagePayloadsEncryptedGuardTest {
    @TempDir
    lateinit var tempDir: File

    private val pngBytes =
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + "payload".toByteArray()

    private fun unlockedCipher(): EncryptedMediaFileCipher {
        val cryptoManager = FakeCryptoManagerPort().apply { isDeviceKeyAvailableValue = true }
        return EncryptedMediaFileCipher(cryptoManager)
    }

    private fun decryptor(cipher: EncryptedMediaFileCipher): (ByteArray) -> ByteArray? =
        { stored -> (cipher.decryptStored(stored) as? MediaFileReadResult.Ok)?.bytes }

    @Test
    fun `plaintext image still builds a payload`() {
        val file = File(tempDir, "plain.png").apply { writeBytes(pngBytes) }

        val payloads = ImagePayloads.fromUris(listOf(file.toURI().toString()))

        assertEquals(1, payloads.size)
        assertEquals("image/png", payloads.single().mimeType)
        assertEquals(pngBytes.size.toLong(), payloads.single().byteCount)
    }

    @Test
    fun `encrypted image with decryptor builds payload from plaintext bytes`() {
        val cipher = unlockedCipher()
        val encrypted = cipher.encrypt(pngBytes).getOrThrow()
        val file = File(tempDir, "encrypted.png").apply { writeBytes(encrypted) }

        val payloads = ImagePayloads.fromUris(listOf(file.toURI().toString()), decryptor(cipher))

        val payload = payloads.single()
        assertArrayEquals(pngBytes, payload.bytes)
        assertEquals("image/png", payload.mimeType)
        assertEquals(pngBytes.size.toLong(), payload.byteCount)
        val expectedSha = MessageDigest.getInstance("SHA-256").digest(pngBytes)
            .joinToString("") { "%02x".format(it) }
        assertEquals(expectedSha, payload.sha256)
    }

    @Test
    fun `encrypted image without decryptor is refused instead of sent as ciphertext`() {
        val encrypted = EncryptedMediaFileFormat.withHeader(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        val file = File(tempDir, "encrypted.png").apply { writeBytes(encrypted) }

        assertThrows(IllegalStateException::class.java) {
            ImagePayloads.fromUris(listOf(file.toURI().toString()))
        }
        assertThrows(IllegalStateException::class.java) {
            ImagePayloads.summarizeUris(listOf(file.toURI().toString()))
        }
    }

    @Test
    fun `encrypted image with locked decryptor fails closed`() {
        val encrypted = unlockedCipher().encrypt(pngBytes).getOrThrow()
        val file = File(tempDir, "encrypted_locked.png").apply { writeBytes(encrypted) }
        val lockedCipher = EncryptedMediaFileCipher(FakeCryptoManagerPort().apply { isDeviceKeyAvailableValue = false })

        assertThrows(IllegalStateException::class.java) {
            ImagePayloads.fromUris(listOf(file.toURI().toString()), decryptor(lockedCipher))
        }
    }
}
