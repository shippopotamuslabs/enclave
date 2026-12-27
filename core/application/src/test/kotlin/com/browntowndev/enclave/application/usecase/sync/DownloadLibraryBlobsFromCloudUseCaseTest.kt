package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobDownload
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeLibraryCloudSyncPort
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DownloadLibraryBlobsFromCloudUseCaseTest {
    private val syncPort = FakeLibraryCloudSyncPort()
    private val storage = MapCloudStorage()
    private val crypto = AadValidatingCryptoManager()
    private var currentUid: String? = "uid-1"

    private val useCase =
        DownloadLibraryBlobsFromCloudUseCase(
            syncPort = syncPort,
            cloudStoragePort = storage,
            cryptoManager = crypto,
            userIdProvider = { currentUid },
        )

    @Test
    fun `downloads and decrypts primary and preview blobs for docgen and CAC`() =
        runTest {
            val docBytes = "pdf-bytes".toByteArray()
            val previewBytes = "preview-png".toByteArray()
            storage.objects["users/uid-1/library/doc-1"] =
                crypto.encryptForTest(docBytes, VaultAadContexts.cloudBlob("LibraryItemEntity", "doc-1"))
            storage.objects["users/uid-1/library/doc-1/preview"] =
                crypto.encryptForTest(previewBytes, VaultAadContexts.cloudBlob("LibraryItemPreview", "doc-1"))
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        mimeType = "application/pdf",
                        mediaType = null,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = true,
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed(emptyList()), outcome)
            assertArrayEquals(docBytes, syncPort.materializedFiles["doc-1"])
            assertArrayEquals(previewBytes, syncPort.materializedPreviews["doc-1"])
        }

    @Test
    fun `falls back to legacy null-AAD decryption for existing studio media blobs`() =
        runTest {
            val mediaBytes = byteArrayOf(1, 2, 3, 4)
            storage.objects["users/uid-1/media/m-legacy"] = crypto.encryptForTest(mediaBytes, null)
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "m-legacy",
                        sourceKind = LibrarySourceKind.STUDIO_MEDIA,
                        mimeType = "image/png",
                        mediaType = "IMAGE",
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed(emptyList()), outcome)
            assertArrayEquals(mediaBytes, syncPort.materializedFiles["m-legacy"])
        }

    @Test
    fun `isolates preview failure so primary blob still materializes`() =
        runTest {
            val docBytes = "html-bytes".toByteArray()
            storage.objects["users/uid-1/library/cac-1"] =
                crypto.encryptForTest(docBytes, VaultAadContexts.cloudBlob("LibraryItemEntity", "cac-1"))
            storage.objects["users/uid-1/library/cac-1/preview"] = byteArrayOf(0x7F, 0x7F)
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "cac-1",
                        sourceKind = LibrarySourceKind.CAC,
                        mimeType = "text/html",
                        mediaType = null,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = true,
                    ),
                )

            val outcome = useCase("uid-1") as DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed

            assertArrayEquals(docBytes, syncPort.materializedFiles["cac-1"])
            assertTrue(syncPort.materializedPreviews.isEmpty())
            assertEquals(1, outcome.failures.size)
        }

    @Test
    fun `returns Locked when vault has no cached key and Aborted on session mismatch`() =
        runTest {
            crypto.hasCachedKeyValue = false
            assertEquals(DownloadLibraryBlobsFromCloudUseCase.Outcome.Locked, useCase("uid-1"))

            crypto.hasCachedKeyValue = true
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        mimeType = "application/pdf",
                        mediaType = null,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                    ),
                )
            currentUid = "other-user"
            assertEquals(DownloadLibraryBlobsFromCloudUseCase.Outcome.Aborted, useCase("uid-1"))
        }

    private class MapCloudStorage : CloudStoragePort {
        val objects = mutableMapOf<String, ByteArray>()

        override suspend fun downloadBytes(
            path: String,
            maxBytes: Long,
        ): ByteArray = objects[path] ?: error("Missing $path")

        override suspend fun uploadBytes(
            path: String,
            bytes: ByteArray,
        ) {
            objects[path] = bytes
        }

        override suspend fun downloadUrl(path: String): String = "https://storage.test/$path"

        override suspend fun exists(path: String): Boolean = objects.containsKey(path)

        override suspend fun delete(path: String) {
            objects.remove(path)
        }

        override fun bucketName(): String = "bucket-test"
    }

    private class AadValidatingCryptoManager : CryptoManagerPort by FakeCryptoManagerPort() {
        var hasCachedKeyValue: Boolean = true

        override fun hasCachedKey(): Boolean = hasCachedKeyValue

        fun encryptForTest(
            plaintext: ByteArray,
            aad: ByteArray?,
        ): ByteArray {
            val tag = (aad ?: ByteArray(0)).size.toByte()
            val header = byteArrayOf(tag) + (aad ?: ByteArray(0))
            return header + plaintext
        }

        override fun decryptBytes(
            ciphertext: ByteArray,
            aad: ByteArray?,
        ): Result<ByteArray> {
            val expectedAad = aad ?: ByteArray(0)
            if (ciphertext.isEmpty()) return Result.failure(IllegalArgumentException("empty"))
            val tagLen = ciphertext[0].toInt() and 0xFF
            if (1 + tagLen > ciphertext.size) return Result.failure(IllegalArgumentException("bad header"))
            val storedAad = ciphertext.copyOfRange(1, 1 + tagLen)
            if (!storedAad.contentEquals(expectedAad)) {
                return Result.failure(IllegalStateException("AAD mismatch"))
            }
            return Result.success(ciphertext.copyOfRange(1 + tagLen, ciphertext.size))
        }
    }
}
