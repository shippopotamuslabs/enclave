package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseExtension
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseTest
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.repository.testSensitiveSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File
import java.nio.file.Files
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.assertFailsWith

@ExtendWith(RobolectricExtension::class, InMemoryEnclaveDatabaseExtension::class)
@Tag("slow")
class LibraryCloudSyncAdapterTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var context: Context
    private lateinit var database: EnclaveDatabase
    private lateinit var uploadAdapter: LibraryBlobUploadSyncAdapter
    private lateinit var downloadAdapter: LibraryBlobDownloadSyncAdapter
    private lateinit var tempDir: File
    private val localEncryption = FakeLocalDataEncryptionService()
    private val crypto = AesGcmTestCrypto()
    private val mediaStore = EncryptedMediaFileStore(crypto)
    private val healer = testSensitiveSelfHealer(localEncryption, FakeLoggingPort())

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = currentInMemoryEnclaveDatabase()
        tempDir = Files.createTempDirectory("lib_adapter_test").toFile()
        File(context.filesDir, LIBRARY_FILES_DIR).deleteRecursively()
        File(context.filesDir, LIBRARY_PREVIEWS_DIR).deleteRecursively()
        context.filesDir.listFiles { f -> f.name.startsWith("studio_synced_") }?.forEach(File::delete)
        uploadAdapter =
            LibraryBlobUploadSyncAdapter(
                context = context,
                libraryItemSyncDao = database.libraryItemSyncDao(),
                mediaStore = mediaStore,
                healer = healer,
            )
        downloadAdapter =
            LibraryBlobDownloadSyncAdapter(
                context = context,
                libraryItemDao = database.libraryItemDao(),
                libraryItemSyncDao = database.libraryItemSyncDao(),
                mediaStore = mediaStore,
                healer = healer,
            )
    }

    @Test
    fun `pendingUploads includes PENDING_UPLOAD recovers FAILED with local file skips FAILED without file and handles previewOnly`() =
        runTest {
            val pendingFile = File(tempDir, "pending.pdf").also { it.writeText("p") }
            val recoveredFile = File(tempDir, "recovered.png").also { it.writeText("r") }
            val previewFile = File(tempDir, "preview.png").also { it.writeText("prev") }

            insertEncrypted(item(id = "u-pending", syncStatus = "PENDING_UPLOAD", localUri = "file://${pendingFile.absolutePath}"))
            insertEncrypted(item(id = "u-fail-ok", syncStatus = "FAILED", localUri = "file://${recoveredFile.absolutePath}"))
            insertEncrypted(item(id = "u-fail-missing", syncStatus = "FAILED", localUri = "file://${tempDir.absolutePath}/missing.png"))
            insertEncrypted(
                item(
                    id = "u-preview-only",
                    syncStatus = "UPLOADED",
                    localUri = "",
                    remoteUrl = "https://r/primary",
                    previewUri = "file://${previewFile.absolutePath}",
                    remotePreviewUrl = null,
                ),
            )
            insertEncrypted(
                item(
                    id = "u-preview-missing",
                    syncStatus = "UPLOADED",
                    localUri = "",
                    remoteUrl = "https://r/primary2",
                    previewUri = "file://${tempDir.absolutePath}/no-prev.png",
                    remotePreviewUrl = null,
                ),
            )

            val pending = uploadAdapter.pendingUploads().map { it.id }.toSet()

            assertEquals(setOf("u-pending", "u-fail-ok", "u-preview-only"), pending)
        }

    @Test
    fun `pendingDownloads skips existing local file and null remoteUrl and reports previewOnly`() =
        runTest {
            val existingFile = File(tempDir, "exists.pdf").also { it.writeText("ok") }
            val existingPreview = File(tempDir, "exists_prev.png").also { it.writeText("ok") }

            insertEncrypted(
                item(
                    id = "d-present",
                    syncStatus = "UPLOADED",
                    localUri = "file://${existingFile.absolutePath}",
                    remoteUrl = "https://r/1",
                    previewUri = "file://${existingPreview.absolutePath}",
                    remotePreviewUrl = "https://r/1-p",
                ),
            )
            insertEncrypted(item(id = "d-no-remote", syncStatus = "UPLOADED", localUri = "", remoteUrl = null))
            insertEncrypted(
                item(
                    id = "d-preview-only",
                    syncStatus = "UPLOADED",
                    localUri = "file://${existingFile.absolutePath}",
                    remoteUrl = "https://r/2",
                    previewUri = "",
                    remotePreviewUrl = "https://r/2-p",
                ),
            )
            insertEncrypted(
                item(
                    id = "d-primary-only",
                    syncStatus = "UPLOADED",
                    localUri = "",
                    remoteUrl = "https://r/3",
                    remotePreviewUrl = null,
                ),
            )

            val downloads = downloadAdapter.pendingDownloads().associateBy { it.id }

            assertEquals(setOf("d-preview-only", "d-primary-only"), downloads.keys)
            val previewOnly = requireNotNull(downloads["d-preview-only"])
            assertFalse(previewOnly.needsPrimaryBlob)
            assertTrue(previewOnly.needsPreviewBlob)
            val primaryOnly = requireNotNull(downloads["d-primary-only"])
            assertTrue(primaryOnly.needsPrimaryBlob)
            assertFalse(primaryOnly.needsPreviewBlob)
        }

    @Test
    fun `materializeDownloadedFile routes STUDIO_MEDIA and DOCGEN CAC to encrypted targets and preserves pendingSync`() =
        runTest {
            val mediaPlain = "PNG-MEDIA-BYTES".toByteArray()
            val cacPlain = "<html>cac</html>".toByteArray()
            insertEncrypted(
                item(
                    id = "m-1",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    mimeType = "image/png",
                    mediaType = "IMAGE",
                    syncStatus = "UPLOADED",
                    pendingSync = 0,
                ),
            )
            insertEncrypted(
                item(
                    id = "c-1",
                    segment = "DOCUMENTS",
                    sourceKind = "CAC",
                    mimeType = "text/html",
                    syncStatus = "UPLOADED",
                    pendingSync = 1,
                ),
            )

            downloadAdapter.materializeDownloadedFile("m-1", mediaPlain)
            downloadAdapter.materializeDownloadedFile("c-1", cacPlain)

            val mediaRow = decrypt(requireNotNull(database.libraryItemDao().getItemById("m-1")))
            val cacRow = decrypt(requireNotNull(database.libraryItemDao().getItemById("c-1")))
            val mediaFile = File(mediaRow.localUri.removePrefix("file://"))
            val cacFile = File(cacRow.localUri.removePrefix("file://"))

            assertEquals(context.filesDir, mediaFile.parentFile)
            assertTrue(mediaFile.name.startsWith("studio_synced_m-1."))
            assertEquals(File(context.filesDir, LIBRARY_FILES_DIR), cacFile.parentFile)
            assertTrue(cacFile.name.startsWith("library_synced_c-1."))
            assertFalse(mediaFile.readBytes().contentEquals(mediaPlain))
            assertFalse(cacFile.readBytes().contentEquals(cacPlain))
            assertArrayEquals(mediaPlain, mediaStore.readDecryptedOrNull(mediaFile))
            assertArrayEquals(cacPlain, mediaStore.readDecryptedOrNull(cacFile))
            assertEquals(0, mediaRow.pendingSync)
            assertEquals(1, cacRow.pendingSync)
        }

    @Test
    fun `materializeDownloadedPreview is a no-op when row is missing or deleted`() =
        runTest {
            downloadAdapter.materializeDownloadedPreview("missing-id", "PREVIEW".toByteArray())
            val missingFile = File(File(context.filesDir, LIBRARY_PREVIEWS_DIR), "library_preview_missing-id.png")
            assertFalse(missingFile.exists())

            insertEncrypted(item(id = "deleted-id", syncStatus = "UPLOADED", deleted = true))
            downloadAdapter.materializeDownloadedPreview("deleted-id", "PREVIEW".toByteArray())
            val deletedFile = File(File(context.filesDir, LIBRARY_PREVIEWS_DIR), "library_preview_deleted-id.png")
            assertFalse(deletedFile.exists())
            assertNull(database.libraryItemDao().getItemById("deleted-id"))
        }

    @Test
    fun `invalid sourceKind throws IllegalArgumentException`() =
        runTest {
            val f = File(tempDir, "bad.bin").also { it.writeText("x") }
            insertEncrypted(
                item(
                    id = "bad-kind",
                    sourceKind = "UNKNOWN_KIND",
                    syncStatus = "PENDING_UPLOAD",
                    localUri = "file://${f.absolutePath}",
                ),
            )

            assertFailsWith<IllegalArgumentException> {
                uploadAdapter.pendingUploads()
            }
        }

    private suspend fun insertEncrypted(entity: LibraryItemEntity) {
        database.libraryItemDao().insertItem(SensitiveEntityFieldEncryptors.encrypt(entity, healer))
    }

    private fun decrypt(entity: LibraryItemEntity): LibraryItemEntity = SensitiveEntityFieldEncryptors.decrypt(entity, healer, null)

    private fun item(
        id: String,
        segment: String = "DOCUMENTS",
        sourceKind: String = "CAC",
        mimeType: String = "application/pdf",
        mediaType: String? = null,
        syncStatus: String = "PENDING_UPLOAD",
        localUri: String = "",
        remoteUrl: String? = null,
        previewUri: String? = null,
        remotePreviewUrl: String? = null,
        deleted: Boolean = false,
        pendingSync: Int = 0,
    ) = LibraryItemEntity(
        id = id,
        title = "Title $id",
        mimeType = mimeType,
        segment = segment,
        sourceKind = sourceKind,
        mediaType = mediaType,
        syncStatus = syncStatus,
        localUri = localUri,
        remoteUrl = remoteUrl,
        previewUri = previewUri,
        remotePreviewUrl = remotePreviewUrl,
        deleted = deleted,
        pendingSync = pendingSync,
        updatedAt = 100L,
    )

    private class AesGcmTestCrypto : CryptoManagerPort by FakeCryptoManagerPort() {
        private val key = SecretKeySpec(ByteArray(32) { (it + 7).toByte() }, "AES")
        private val random = SecureRandom()

        override fun hasCachedKey(): Boolean = true

        override fun encryptBytes(
            data: ByteArray,
            aad: ByteArray?,
        ): Result<ByteArray> =
            runCatching {
                val iv = ByteArray(12).also(random::nextBytes)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
                if (aad != null) cipher.updateAAD(aad)
                iv + cipher.doFinal(data)
            }

        override fun decryptBytes(
            ciphertext: ByteArray,
            aad: ByteArray?,
        ): Result<ByteArray> =
            runCatching {
                val iv = ciphertext.copyOfRange(0, 12)
                val payload = ciphertext.copyOfRange(12, ciphertext.size)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                if (aad != null) cipher.updateAAD(aad)
                cipher.doFinal(payload)
            }
    }
}
