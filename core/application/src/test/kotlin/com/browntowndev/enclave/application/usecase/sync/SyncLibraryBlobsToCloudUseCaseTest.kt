package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDeletion
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobUpload
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeCloudStoragePort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeLibraryBlobUploadSyncPort
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SyncLibraryBlobsToCloudUseCaseTest {
    private val syncPort = FakeLibraryBlobUploadSyncPort()
    private val storage = FakeCloudStoragePort()
    private val crypto = RecordingXorCryptoManager()
    private var currentUid: String? = "uid-1"

    private val useCase =
        SyncLibraryBlobsToCloudUseCase(
            syncPort = syncPort,
            cloudStoragePort = storage,
            cryptoManager = crypto,
            userIdProvider = { currentUid },
        )

    @Test
    fun `returns Locked without touching storage when vault has no cached key`() =
        runTest {
            crypto.isDeviceKeyAvailableValue = false
            syncPort.pendingUploadsList =
                listOf(
                    PendingLibraryBlobUpload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        localUri = "file:///doc.pdf",
                        previewUri = null,
                        remoteUrl = null,
                        remotePreviewUrl = null,
                        stagingDownloadUrl = null,
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Locked, outcome)
            assertTrue(storage.objects.isEmpty())
        }

    @Test
    fun `returns NoWork when there are no pending uploads or deletions`() =
        runTest {
            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.NoWork, outcome)
        }

    @Test
    fun `uploads docgen and CAC blobs with previews as ciphertext under library path`() =
        runTest {
            val docBytes = "PDF-secret-content".toByteArray()
            val docPreview = "PNG-doc-preview".toByteArray()
            val htmlBytes = "<html>living doc</html>".toByteArray()
            syncPort.localFiles["file:///doc.pdf"] = docBytes
            syncPort.localFiles["file:///doc.png"] = docPreview
            syncPort.localFiles["file:///app.html"] = htmlBytes
            syncPort.pendingUploadsList =
                listOf(
                    PendingLibraryBlobUpload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        localUri = "file:///doc.pdf",
                        previewUri = "file:///doc.png",
                        remoteUrl = null,
                        remotePreviewUrl = null,
                        stagingDownloadUrl = null,
                    ),
                    PendingLibraryBlobUpload(
                        id = "cac-1",
                        sourceKind = LibrarySourceKind.CAC,
                        localUri = "file:///app.html",
                        previewUri = null,
                        remoteUrl = null,
                        remotePreviewUrl = null,
                        stagingDownloadUrl = null,
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = true), outcome)
            val storedDoc = storage.objects.getValue("users/uid-1/library/doc-1")
            val storedPreview = storage.objects.getValue("users/uid-1/library/doc-1/preview")
            val storedHtml = storage.objects.getValue("users/uid-1/library/cac-1")
            assertFalse(storedDoc.contentEquals(docBytes))
            assertFalse(storedPreview.contentEquals(docPreview))
            assertFalse(storedHtml.contentEquals(htmlBytes))
            assertEquals("https://storage.test/users/uid-1/library/doc-1", syncPort.uploadedPrimaryUrls["doc-1"])
            assertEquals("https://storage.test/users/uid-1/library/doc-1/preview", syncPort.uploadedPreviewUrls["doc-1"])
            assertEquals("https://storage.test/users/uid-1/library/cac-1", syncPort.uploadedPrimaryUrls["cac-1"])
            assertArrayEquals(
                VaultAadContexts.cloudBlob("LibraryItemEntity", "doc-1"),
                crypto.aadByCall[0],
            )
            assertArrayEquals(
                VaultAadContexts.cloudBlob("LibraryItemPreview", "doc-1"),
                crypto.aadByCall[1],
            )
        }

    @Test
    fun `keeps legacy media path and StudioMediaEntity AAD for studio media`() =
        runTest {
            val mediaBytes = byteArrayOf(10, 20, 30)
            syncPort.localFiles["file:///img.png"] = mediaBytes
            syncPort.pendingUploadsList =
                listOf(
                    PendingLibraryBlobUpload(
                        id = "m-1",
                        sourceKind = LibrarySourceKind.STUDIO_MEDIA,
                        localUri = "file:///img.png",
                        previewUri = null,
                        remoteUrl = null,
                        remotePreviewUrl = null,
                        stagingDownloadUrl = null,
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = true), outcome)
            assertTrue("users/uid-1/media/m-1" in storage.objects)
            assertArrayEquals(
                VaultAadContexts.cloudBlob("StudioMediaEntity", "m-1"),
                crypto.aadByCall.single(),
            )
        }

    @Test
    fun `uploads preview only when primary remote url already exists`() =
        runTest {
            val previewBytes = byteArrayOf(7, 8, 9)
            syncPort.localFiles["file:///prev.png"] = previewBytes
            syncPort.pendingUploadsList =
                listOf(
                    PendingLibraryBlobUpload(
                        id = "doc-2",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        localUri = "file:///missing-primary.pdf",
                        previewUri = "file:///prev.png",
                        remoteUrl = "https://storage.test/users/uid-1/library/doc-2",
                        remotePreviewUrl = null,
                        stagingDownloadUrl = null,
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = true), outcome)
            assertTrue("users/uid-1/library/doc-2/preview" in storage.objects)
            assertTrue(syncPort.uploadedPrimaryUrls.isEmpty())
            assertEquals("https://storage.test/users/uid-1/library/doc-2/preview", syncPort.uploadedPreviewUrls["doc-2"])
        }

    @Test
    fun `persists primary upload and marks metadata updated even when preview file is missing`() =
        runTest {
            syncPort.localFiles["file:///doc.pdf"] = byteArrayOf(1, 2, 3)
            syncPort.pendingUploadsList =
                listOf(
                    PendingLibraryBlobUpload(
                        id = "doc-3",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        localUri = "file:///doc.pdf",
                        previewUri = "file:///missing-prev.png",
                        remoteUrl = null,
                        remotePreviewUrl = null,
                        stagingDownloadUrl = null,
                    ),
                )

            val outcome = useCase("uid-1") as SyncLibraryBlobsToCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertTrue(outcome.anyMetadataUpdated)
            assertEquals("https://storage.test/users/uid-1/library/doc-3", syncPort.uploadedPrimaryUrls["doc-3"])
            assertTrue(syncPort.uploadedPreviewUrls.isEmpty())
        }

    @Test
    fun `marks upload failed when primary local file is missing`() =
        runTest {
            syncPort.pendingUploadsList =
                listOf(
                    PendingLibraryBlobUpload(
                        id = "doc-missing",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        localUri = "file:///gone.pdf",
                        previewUri = "file:///prev.png",
                        remoteUrl = null,
                        remotePreviewUrl = null,
                        stagingDownloadUrl = null,
                    ),
                )

            val outcome = useCase("uid-1") as SyncLibraryBlobsToCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertFalse(outcome.anyMetadataUpdated)
            assertEquals(listOf("doc-missing"), syncPort.failedUploadIds)
            assertTrue(storage.objects.isEmpty())
        }

    @Test
    fun `reuses staged primary url when object already exists`() =
        runTest {
            storage.objects["users/uid-1/library/doc-staged"] = byteArrayOf(9, 9)
            syncPort.pendingUploadsList =
                listOf(
                    PendingLibraryBlobUpload(
                        id = "doc-staged",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        localUri = "file:///gone.pdf",
                        previewUri = null,
                        remoteUrl = null,
                        remotePreviewUrl = null,
                        stagingDownloadUrl = "https://storage.test/users/uid-1/library/doc-staged",
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = true), outcome)
            assertEquals(
                "https://storage.test/users/uid-1/library/doc-staged",
                syncPort.uploadedPrimaryUrls["doc-staged"],
            )
            assertTrue(crypto.aadByCall.isEmpty())
        }

    @Test
    fun `deletes both primary and preview blobs for pending deletion`() =
        runTest {
            storage.objects["users/uid-1/library/doc-del"] = byteArrayOf(1)
            storage.objects["users/uid-1/library/doc-del/preview"] = byteArrayOf(2)
            storage.objects["users/uid-1/media/m-del"] = byteArrayOf(3)
            syncPort.pendingDeletionsList =
                listOf(
                    PendingLibraryBlobDeletion(id = "doc-del", sourceKind = LibrarySourceKind.CAC, hasRemotePreview = true),
                    PendingLibraryBlobDeletion(id = "m-del", sourceKind = LibrarySourceKind.STUDIO_MEDIA, hasRemotePreview = false),
                )

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = false), outcome)
            assertTrue(storage.objects.isEmpty())
            assertEquals(listOf("doc-del", "m-del"), syncPort.cloudDeletedIds)
        }

    @Test
    fun `aborts between items when signed-in user changes mid-run`() =
        runTest {
            syncPort.localFiles["file:///doc1.pdf"] = byteArrayOf(1, 2)
            syncPort.localFiles["file:///doc2.pdf"] = byteArrayOf(3, 4)
            syncPort.pendingUploadsList =
                listOf(
                    PendingLibraryBlobUpload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        localUri = "file:///doc1.pdf",
                        previewUri = null,
                        remoteUrl = null,
                        remotePreviewUrl = null,
                        stagingDownloadUrl = null,
                    ),
                    PendingLibraryBlobUpload(
                        id = "doc-2",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        localUri = "file:///doc2.pdf",
                        previewUri = null,
                        remoteUrl = null,
                        remotePreviewUrl = null,
                        stagingDownloadUrl = null,
                    ),
                )
            syncPort.onAfterMarkUploaded = { uploadedId ->
                if (uploadedId == "doc-1") currentUid = "other-user"
            }

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Aborted, outcome)
            assertEquals(setOf("doc-1"), syncPort.uploadedPrimaryUrls.keys)
            assertFalse("users/uid-1/library/doc-2" in storage.objects)
        }

    private class RecordingXorCryptoManager : CryptoManagerPort by FakeCryptoManagerPort() {
        var isDeviceKeyAvailableValue: Boolean = true
        val aadByCall = mutableListOf<ByteArray?>()

        override fun isDeviceKeyAvailable(): Boolean = isDeviceKeyAvailableValue

        override fun encryptBytes(
            data: ByteArray,
            aad: ByteArray?,
        ): Result<ByteArray> {
            aadByCall += aad
            return Result.success(ByteArray(data.size) { index -> (data[index].toInt() xor 0x5A).toByte() })
        }
    }
}
