package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.domain.model.media.EncryptedMediaFileFormat
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * ENC-356 slice C: at-rest encryption for media files. Uses the real
 * [CryptoManagerImpl] (AES-GCM) so ciphertext/magic assertions are meaningful.
 */
class EncryptedMediaFileStoreTest {
    @TempDir
    lateinit var tempDir: File

    private fun unlockedStore(): EncryptedMediaFileStore {
        val cryptoManager = CryptoManagerImpl()
        cryptoManager.cacheDek(cryptoManager.generateDek()).getOrThrow()
        return EncryptedMediaFileStore(cryptoManager)
    }

    private fun lockedStore(): EncryptedMediaFileStore {
        val cryptoManager = CryptoManagerImpl()
        cryptoManager.clearKey()
        return EncryptedMediaFileStore(cryptoManager)
    }

    private val pngBytes =
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) +
            "fake-png-payload".toByteArray()
    private val jpegBytes =
        byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) +
            "fake-jpeg-payload".toByteArray()
    private val pdfBytes = "%PDF-1.7 fake-pdf-payload".toByteArray()

    @Test
    fun `round-trip writes ciphertext without PNG JPEG or PDF magic`() {
        val store = unlockedStore()
        val kinds =
            listOf(
                "studio_test.png" to pngBytes,
                "chat-image-test.jpg" to jpegBytes,
                "Artifact_test.pdf" to pdfBytes,
            )

        for ((name, plaintext) in kinds) {
            val file = File(tempDir, name)
            store.writeEncryptedOrThrow(file, plaintext)

            val onDisk = file.readBytes()
            assertTrue(EncryptedMediaFileFormat.isEncrypted(onDisk), name)
            assertFalse(onDisk.startsWith(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)), name)
            assertFalse(onDisk.startsWith(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())), name)
            assertFalse(onDisk.startsWith("%PDF".toByteArray()), name)

            val read = store.readDecrypted(file)
            assertTrue(read is MediaFileReadResult.Ok, name)
            read as MediaFileReadResult.Ok
            assertFalse(read.wasLegacyPlaintext, name)
            assertArrayEquals(plaintext, read.bytes, name)
        }
    }

    @Test
    fun `legacy plaintext migrates to ciphertext on first unlocked read`() {
        val store = unlockedStore()
        val file = File(tempDir, "studio_legacy.png")
        file.writeBytes(pngBytes)

        val first = store.readDecrypted(file) as MediaFileReadResult.Ok
        assertTrue(first.wasLegacyPlaintext)
        assertArrayEquals(pngBytes, first.bytes)

        val onDisk = file.readBytes()
        assertTrue(EncryptedMediaFileFormat.isEncrypted(onDisk))
        assertFalse(onDisk.startsWith(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)))

        val second = store.readDecrypted(file) as MediaFileReadResult.Ok
        assertFalse(second.wasLegacyPlaintext)
        assertArrayEquals(pngBytes, second.bytes)
    }

    @Test
    fun `locked write fails closed and writes no plaintext file`() {
        val store = lockedStore()
        val file = File(tempDir, "studio_locked.png")

        val result = store.writeEncrypted(file, pngBytes)
        assertTrue(result.isFailure)
        assertFalse(file.exists())

        assertThrows(EncryptionLockedException::class.java) {
            store.writeEncryptedOrThrow(file, pngBytes)
        }
        assertFalse(file.exists())
    }

    @Test
    fun `locked read of legacy plaintext fails closed and leaves file untouched`() {
        val file = File(tempDir, "studio_legacy_locked.png")
        file.writeBytes(pngBytes)

        val result = lockedStore().readDecrypted(file)

        assertEquals(MediaFileReadResult.Locked, result)
        // Never served, never migrated/deleted while locked.
        assertArrayEquals(pngBytes, file.readBytes())
    }

    @Test
    fun `locked read of ciphertext fails closed`() {
        val file = File(tempDir, "studio_ciphertext_locked.png")
        unlockedStore().writeEncryptedOrThrow(file, jpegBytes)

        val result = lockedStore().readDecrypted(file)

        assertEquals(MediaFileReadResult.Locked, result)
    }

    @Test
    fun `corrupt ciphertext returns typed Corrupt`() {
        val store = unlockedStore()
        val file = File(tempDir, "studio_corrupt.png")
        store.writeEncryptedOrThrow(file, pngBytes)
        val tampered = file.readBytes()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
        file.writeBytes(tampered)

        val result = store.readDecrypted(file)

        assertTrue(result is MediaFileReadResult.Corrupt)
    }

    @Test
    fun `missing file is NotFound and readDecryptedOrNull is null only for missing`() {
        val store = unlockedStore()
        val missing = File(tempDir, "does-not-exist.png")

        assertEquals(MediaFileReadResult.NotFound, store.readDecrypted(missing))
        assertNull(store.readDecryptedOrNull(missing))

        val legacy = File(tempDir, "studio_legacy_or_null.png")
        legacy.writeBytes(pdfBytes)
        assertEquals(MediaFileReadResult.Locked, lockedStore().readDecrypted(legacy))
        assertThrows(EncryptionLockedException::class.java) {
            lockedStore().readDecryptedOrNull(legacy)
        }
    }

    @Test
    fun `empty file round-trips and legacy empty file migrates`() {
        val store = unlockedStore()
        val file = File(tempDir, "studio_empty.png")
        store.writeEncryptedOrThrow(file, ByteArray(0))
        val read = store.readDecrypted(file) as MediaFileReadResult.Ok
        assertEquals(0, read.bytes.size)

        val legacy = File(tempDir, "studio_empty_legacy.png")
        legacy.writeBytes(ByteArray(0))
        val legacyRead = store.readDecrypted(legacy) as MediaFileReadResult.Ok
        assertTrue(legacyRead.wasLegacyPlaintext)
        assertEquals(0, legacyRead.bytes.size)
        assertTrue(EncryptedMediaFileFormat.isEncrypted(legacy.readBytes()))
    }

    @Test
    fun `short plaintext under five bytes round-trips and migrates`() {
        val store = unlockedStore()
        val short = byteArrayOf(1, 2, 3)
        val file = File(tempDir, "studio_short.png")
        store.writeEncryptedOrThrow(file, short)
        assertArrayEquals(short, (store.readDecrypted(file) as MediaFileReadResult.Ok).bytes)

        val legacy = File(tempDir, "studio_short_legacy.png")
        legacy.writeBytes(short)
        val legacyRead = store.readDecrypted(legacy) as MediaFileReadResult.Ok
        assertTrue(legacyRead.wasLegacyPlaintext)
        assertArrayEquals(short, legacyRead.bytes)
        assertTrue(EncryptedMediaFileFormat.isEncrypted(legacy.readBytes()))
        assertArrayEquals(short, (store.readDecrypted(legacy) as MediaFileReadResult.Ok).bytes)
    }

    @Test
    fun `MAGIC-only truncated ciphertext is Corrupt and file is untouched`() {
        val store = unlockedStore()
        val file = File(tempDir, "studio_magic_only.png")
        file.writeBytes(EncryptedMediaFileFormat.MAGIC)

        val result = store.readDecrypted(file)

        assertTrue(result is MediaFileReadResult.Corrupt)
        assertArrayEquals(EncryptedMediaFileFormat.MAGIC, file.readBytes())
    }

    @Test
    fun `plaintext starting with PCEM magic is Corrupt by contract and untouched`() {
        // Documented collision: a legacy plaintext file that happens to start
        // with PCEM\x01 is indistinguishable from ciphertext, so it reads as
        // Corrupt and is never migrated or modified.
        val store = unlockedStore()
        val collision = EncryptedMediaFileFormat.MAGIC + "not-a-ciphertext".toByteArray()
        val file = File(tempDir, "studio_collision.png")
        file.writeBytes(collision)

        val result = store.readDecrypted(file)

        assertTrue(result is MediaFileReadResult.Corrupt)
        assertArrayEquals(collision, file.readBytes())
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
}
