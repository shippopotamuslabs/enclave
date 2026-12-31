package com.browntowndev.enclave.core.infrastructure.data.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.security.DeviceKeyCryptoManager
import com.browntowndev.enclave.core.infrastructure.data.security.SoftwareDeviceKeyProvider
import com.browntowndev.enclave.core.infrastructure.data.security.UnavailableDeviceKeyProvider
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptionLockedException
import com.browntowndev.enclave.domain.model.media.EncryptedMediaFileFormat
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File
import java.net.URI

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class CachedImageAttachmentStorageTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val pngBytes =
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) +
            "fake-chat-image".toByteArray()

    private fun unlockedStore(): EncryptedMediaFileStore =
        EncryptedMediaFileStore(DeviceKeyCryptoManager(SoftwareDeviceKeyProvider()))

    private fun lockedStore(): EncryptedMediaFileStore =
        EncryptedMediaFileStore(DeviceKeyCryptoManager(UnavailableDeviceKeyProvider()))

    @Test
    fun `stageImage encrypts at rest and readImageBytes round-trips`() =
        runTest {
            val sourceFile = File.createTempFile("source-image", ".png")
            sourceFile.writeBytes(pngBytes)
            val storage = CachedImageAttachmentStorage(context, unlockedStore())

            val stagedUri = storage.stageImage(sourceFile.toURI().toString())
            val stagedFile = File(URI(stagedUri))

            assertTrue(stagedFile.exists())
            val onDisk = stagedFile.readBytes()
            assertTrue(EncryptedMediaFileFormat.isEncrypted(onDisk))
            assertFalse(
                onDisk.size >= 4 &&
                    onDisk[0] == 0x89.toByte() &&
                    onDisk[1] == 0x50.toByte() &&
                    onDisk[2] == 0x4E.toByte() &&
                    onDisk[3] == 0x47.toByte(),
            )

            val read = storage.readImageBytes(stagedUri)
            assertTrue(read is MediaFileReadResult.Ok)
            read as MediaFileReadResult.Ok
            assertFalse(read.wasLegacyPlaintext)
            assertArrayEquals(pngBytes, read.bytes)
        }

    @Test
    fun `legacy plaintext staged file migrates on first read`() =
        runTest {
            val storageDir = File(context.filesDir, "chat-images").apply { mkdirs() }
            val legacy = File(storageDir, "chat-image-legacy.png")
            legacy.writeBytes(pngBytes)
            val storage = CachedImageAttachmentStorage(context, unlockedStore())

            val first = storage.readImageBytes(legacy.toURI().toString()) as MediaFileReadResult.Ok
            assertTrue(first.wasLegacyPlaintext)
            assertArrayEquals(pngBytes, first.bytes)
            assertTrue(EncryptedMediaFileFormat.isEncrypted(legacy.readBytes()))

            val second = storage.readImageBytes(legacy.toURI().toString()) as MediaFileReadResult.Ok
            assertFalse(second.wasLegacyPlaintext)
            assertArrayEquals(pngBytes, second.bytes)
        }

    @Test
    fun `locked stageImage fails closed and creates no file`() {
        val sourceFile = File.createTempFile("source-image-locked", ".png")
        sourceFile.writeBytes(pngBytes)
        val storageDir = File(context.filesDir, "chat-images").apply { mkdirs() }
        val before = storageDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
        val storage = CachedImageAttachmentStorage(context, lockedStore())

        assertThrows(EncryptionLockedException::class.java) {
            runTest { storage.stageImage(sourceFile.toURI().toString()) }
        }

        val after = storageDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
        assertEquals(before, after)
    }

    @Test
    fun `locked readImageBytes does not serve legacy plaintext`() =
        runTest {
            val storageDir = File(context.filesDir, "chat-images").apply { mkdirs() }
            val legacy = File(storageDir, "chat-image-legacy-locked.png")
            legacy.writeBytes(pngBytes)
            val storage = CachedImageAttachmentStorage(context, lockedStore())

            val read = storage.readImageBytes(legacy.toURI().toString())

            assertEquals(MediaFileReadResult.Locked, read)
            assertArrayEquals(pngBytes, legacy.readBytes())
        }
}
