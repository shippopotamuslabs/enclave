package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.content.USER_CONTENT_CHUNK_BYTES
import com.browntowndev.enclave.application.port.content.blobSha3Hex
import com.browntowndev.enclave.application.port.content.decodeBlobManifest
import com.browntowndev.enclave.application.port.content.isBlobManifest
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDeletion
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobUpload
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.core.testing.FakeCloudStoragePort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeLibraryBlobUploadSyncPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SyncLibraryBlobsToCloudUseCaseTest {
    private val syncPort = FakeLibraryBlobUploadSyncPort()
    private val storage = FakeCloudStoragePort()
    private val crypto = FakeCryptoManagerPort().apply { isDeviceKeyAvailableValue = true }
    private val userContent = FakeUserContentPort()
    private var currentUid: String? = "uid-1"
    private var ownerUid: String? = "uid-1"

    private val useCase =
        SyncLibraryBlobsToCloudUseCase(
            syncPort = syncPort,
            cloudStoragePort = storage,
            cryptoManager = crypto,
            userContentPort = userContent,
            localDataOwner = LocalDataOwner(FakeSettingsPort(initial = SettingsData(localDataOwnerUid = ownerUid))),
            userIdProvider = { currentUid },
        )

    private fun pendingUpload(
        id: String,
        sourceKind: LibrarySourceKind = LibrarySourceKind.DOCGEN,
        localUri: String = "file:///$id.bin",
        previewUri: String? = null,
        remoteUrl: String? = null,
        remotePreviewUrl: String? = null,
    ) = PendingLibraryBlobUpload(
        id = id,
        sourceKind = sourceKind,
        localUri = localUri,
        previewUri = previewUri,
        remoteUrl = remoteUrl,
        remotePreviewUrl = remotePreviewUrl,
    )

    @Test
    fun `returns Locked without touching storage or chunks when vault has no cached key`() =
        runTest {
            crypto.isDeviceKeyAvailableValue = false
            syncPort.pendingUploadsList = listOf(pendingUpload(id = "doc-1", localUri = "file:///doc.pdf"))

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Locked, outcome)
            assertTrue(storage.objects.isEmpty())
            assertTrue(userContent.encryptChunkCalls.isEmpty())
        }

    @Test
    fun `returns NoWork when there are no pending uploads or deletions`() =
        runTest {
            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.NoWork, outcome)
        }

    @Test
    fun `aborts before any chunk encrypt when LocalDataOwner differs from signed-in uid`() =
        runTest {
            ownerUid = "other-owner"
            val ownerUseCase =
                SyncLibraryBlobsToCloudUseCase(
                    syncPort = syncPort,
                    cloudStoragePort = storage,
                    cryptoManager = crypto,
                    userContentPort = userContent,
                    localDataOwner = LocalDataOwner(FakeSettingsPort(initial = SettingsData(localDataOwnerUid = ownerUid))),
                    userIdProvider = { currentUid },
                )
            syncPort.localFiles["file:///doc.pdf"] = "PDF-secret-content".toByteArray()
            syncPort.pendingUploadsList = listOf(pendingUpload(id = "doc-1", localUri = "file:///doc.pdf"))

            val outcome = ownerUseCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Aborted, outcome)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
            assertTrue(syncPort.uploadedPrimaryUrls.isEmpty())
            assertTrue(storage.objects.isEmpty())
        }

    @Test
    fun `uploads docgen and CAC blobs with previews as chunk manifests and writes nothing to storage`() =
        runTest {
            val docBytes = "PDF-secret-content".toByteArray()
            val docPreview = "PNG-doc-preview".toByteArray()
            val htmlBytes = "<html>living doc</html>".toByteArray()
            syncPort.localFiles["file:///doc.pdf"] = docBytes
            syncPort.localFiles["file:///doc.png"] = docPreview
            syncPort.localFiles["file:///app.html"] = htmlBytes
            syncPort.pendingUploadsList =
                listOf(
                    pendingUpload(id = "doc-1", localUri = "file:///doc.pdf", previewUri = "file:///doc.png"),
                    pendingUpload(id = "cac-1", sourceKind = LibrarySourceKind.CAC, localUri = "file:///app.html"),
                )

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = true), outcome)
            assertTrue(storage.objects.isEmpty())

            val docManifest = decodeBlobManifest(syncPort.uploadedPrimaryUrls.getValue("doc-1"))
            assertNotNull(docManifest)
            assertEquals("library-blob-doc-1", docManifest!!.entityId)
            assertEquals(docBytes.size.toLong(), docManifest.totalSizeBytes)
            assertEquals(blobSha3Hex(docBytes), docManifest.sha3Hex)
            assertEquals(1, docManifest.chunks.size)
            assertEquals(0, docManifest.chunks.single().index)

            val previewManifest = decodeBlobManifest(syncPort.uploadedPreviewUrls.getValue("doc-1"))
            assertNotNull(previewManifest)
            assertEquals("library-preview-doc-1", previewManifest!!.entityId)
            assertEquals(blobSha3Hex(docPreview), previewManifest.sha3Hex)

            val htmlManifest = decodeBlobManifest(syncPort.uploadedPrimaryUrls.getValue("cac-1"))
            assertEquals("library-blob-cac-1", htmlManifest!!.entityId)
            assertEquals(blobSha3Hex(htmlBytes), htmlManifest.sha3Hex)

            assertEquals(
                listOf(
                    Triple("library-blob-doc-1", 0, docBytes.size),
                    Triple("library-preview-doc-1", 0, docPreview.size),
                    Triple("library-blob-cac-1", 0, htmlBytes.size),
                ),
                userContent.encryptChunkCalls,
            )
            assertTrue(isBlobManifest(syncPort.uploadedPrimaryUrls.getValue("doc-1")))
        }

    @Test
    fun `namespaces studio media chunks under the library-blob entity id`() =
        runTest {
            syncPort.localFiles["file:///img.png"] = byteArrayOf(10, 20, 30)
            syncPort.pendingUploadsList =
                listOf(
                    pendingUpload(
                        id = "m-1",
                        sourceKind = LibrarySourceKind.STUDIO_MEDIA,
                        localUri = "file:///img.png",
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = true), outcome)
            assertTrue(storage.objects.isEmpty())
            assertEquals(listOf(Triple("library-blob-m-1", 0, 3)), userContent.encryptChunkCalls)
            assertEquals("library-blob-m-1", decodeBlobManifest(syncPort.uploadedPrimaryUrls.getValue("m-1"))!!.entityId)
        }

    @Test
    fun `splits large blobs into ordered chunks at most 262144 bytes`() =
        runTest {
            val bytes = ByteArray(USER_CONTENT_CHUNK_BYTES * 2 + 17) { (it % 251).toByte() }
            syncPort.localFiles["file:///big.bin"] = bytes
            syncPort.pendingUploadsList = listOf(pendingUpload(id = "big-1", localUri = "file:///big.bin"))

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = true), outcome)
            assertEquals(
                listOf(
                    Triple("library-blob-big-1", 0, USER_CONTENT_CHUNK_BYTES),
                    Triple("library-blob-big-1", 1, USER_CONTENT_CHUNK_BYTES),
                    Triple("library-blob-big-1", 2, 17),
                ),
                userContent.encryptChunkCalls,
            )
            val manifest = decodeBlobManifest(syncPort.uploadedPrimaryUrls.getValue("big-1"))!!
            assertEquals(3, manifest.chunks.size)
            assertEquals(bytes.size.toLong(), manifest.totalSizeBytes)
            assertEquals(blobSha3Hex(bytes), manifest.sha3Hex)
        }

    @Test
    fun `exact-multiple blob produces no trailing empty chunk`() =
        runTest {
            val bytes = ByteArray(USER_CONTENT_CHUNK_BYTES * 2) { 0x61 }
            syncPort.localFiles["file:///exact.bin"] = bytes
            syncPort.pendingUploadsList = listOf(pendingUpload(id = "exact-1", localUri = "file:///exact.bin"))

            useCase("uid-1")

            assertEquals(listOf(0, 1), userContent.encryptChunkCalls.map { it.second })
            assertEquals(2, decodeBlobManifest(syncPort.uploadedPrimaryUrls.getValue("exact-1"))!!.chunks.size)
        }

    @Test
    fun `empty blob records a zero-chunk manifest and seals nothing`() =
        runTest {
            syncPort.localFiles["file:///empty.bin"] = ByteArray(0)
            syncPort.pendingUploadsList = listOf(pendingUpload(id = "empty-1", localUri = "file:///empty.bin"))

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = true), outcome)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
            val manifest = decodeBlobManifest(syncPort.uploadedPrimaryUrls.getValue("empty-1"))!!
            assertEquals(0L, manifest.totalSizeBytes)
            assertEquals(0, manifest.chunks.size)
            assertEquals(blobSha3Hex(ByteArray(0)), manifest.sha3Hex)
        }

    @Test
    fun `mid-upload chunk failure records no manifest and leaves the entity retriable`() =
        runTest {
            val bytes = ByteArray(USER_CONTENT_CHUNK_BYTES + 5) { 0x62 }
            syncPort.localFiles["file:///big.bin"] = bytes
            syncPort.pendingUploadsList = listOf(pendingUpload(id = "big-1", localUri = "file:///big.bin"))
            userContent.encryptChunkFailureAtIndex = 1

            val outcome = useCase("uid-1") as SyncLibraryBlobsToCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertFalse(outcome.anyMetadataUpdated)
            assertTrue(syncPort.uploadedPrimaryUrls.isEmpty())
            assertEquals(listOf(0, 1), userContent.encryptChunkCalls.map { it.second })
        }

    @Test
    fun `uploads preview only when primary remote value already exists`() =
        runTest {
            syncPort.localFiles["file:///prev.png"] = byteArrayOf(7, 8, 9)
            syncPort.pendingUploadsList =
                listOf(
                    pendingUpload(
                        id = "doc-2",
                        localUri = "file:///missing-primary.pdf",
                        previewUri = "file:///prev.png",
                        remoteUrl = "https://storage.test/users/uid-1/library/doc-2",
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = true), outcome)
            assertTrue(storage.objects.isEmpty())
            assertTrue(syncPort.uploadedPrimaryUrls.isEmpty())
            val previewManifest = decodeBlobManifest(syncPort.uploadedPreviewUrls.getValue("doc-2"))!!
            assertEquals("library-preview-doc-2", previewManifest.entityId)
            assertEquals(listOf(Triple("library-preview-doc-2", 0, 3)), userContent.encryptChunkCalls)
        }

    @Test
    fun `persists primary manifest even when preview file is missing`() =
        runTest {
            syncPort.localFiles["file:///doc.pdf"] = byteArrayOf(1, 2, 3)
            syncPort.pendingUploadsList =
                listOf(pendingUpload(id = "doc-3", localUri = "file:///doc.pdf", previewUri = "file:///missing-prev.png"))

            val outcome = useCase("uid-1") as SyncLibraryBlobsToCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertTrue(outcome.anyMetadataUpdated)
            assertTrue(isBlobManifest(syncPort.uploadedPrimaryUrls["doc-3"]))
            assertTrue(syncPort.uploadedPreviewUrls.isEmpty())
        }

    @Test
    fun `marks upload failed when primary local file is missing`() =
        runTest {
            syncPort.pendingUploadsList =
                listOf(pendingUpload(id = "doc-missing", localUri = "file:///gone.pdf", previewUri = "file:///prev.png"))

            val outcome = useCase("uid-1") as SyncLibraryBlobsToCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertFalse(outcome.anyMetadataUpdated)
            assertEquals(listOf("doc-missing"), syncPort.failedUploadIds)
            assertTrue(storage.objects.isEmpty())
            assertTrue(userContent.encryptChunkCalls.isEmpty())
        }

    @Test
    fun `legacy staged URL does not skip the chunk upload`() =
        runTest {
            syncPort.localFiles["file:///doc-staged.pdf"] = byteArrayOf(9, 9)
            syncPort.pendingUploadsList =
                listOf(
                    pendingUpload(
                        id = "doc-staged",
                        localUri = "file:///doc-staged.pdf",
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = true), outcome)
            assertTrue(isBlobManifest(syncPort.uploadedPrimaryUrls["doc-staged"]))
            assertEquals(listOf(Triple("library-blob-doc-staged", 0, 2)), userContent.encryptChunkCalls)
            assertTrue(storage.objects.isEmpty())
        }

    @Test
    fun `deletes both primary and preview legacy blobs for pending deletion`() =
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
                    pendingUpload(id = "doc-1", localUri = "file:///doc1.pdf"),
                    pendingUpload(id = "doc-2", localUri = "file:///doc2.pdf"),
                )
            syncPort.onAfterMarkUploaded = { uploadedId ->
                if (uploadedId == "doc-1") currentUid = "other-user"
            }

            val outcome = useCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Aborted, outcome)
            assertEquals(setOf("doc-1"), syncPort.uploadedPrimaryUrls.keys)
            assertEquals(listOf(Triple("library-blob-doc-1", 0, 2)), userContent.encryptChunkCalls)
            assertArrayEquals(byteArrayOf(1, 2), syncPort.localFiles["file:///doc1.pdf"])
        }

    @Test
    fun `null LocalDataOwner proceeds with the upload when a uid is signed in`() =
        runTest {
            val nullOwnerUseCase =
                SyncLibraryBlobsToCloudUseCase(
                    syncPort = syncPort,
                    cloudStoragePort = storage,
                    cryptoManager = crypto,
                    userContentPort = userContent,
                    localDataOwner = LocalDataOwner(FakeSettingsPort(initial = SettingsData(localDataOwnerUid = null))),
                    userIdProvider = { currentUid },
                )
            syncPort.localFiles["file:///doc.pdf"] = "PDF-bytes".toByteArray()
            syncPort.pendingUploadsList = listOf(pendingUpload(id = "doc-1", localUri = "file:///doc.pdf"))

            val outcome = nullOwnerUseCase("uid-1")

            assertEquals(SyncLibraryBlobsToCloudUseCase.Outcome.Completed(emptyList(), anyMetadataUpdated = true), outcome)
            assertEquals(listOf(Triple("library-blob-doc-1", 0, 9)), userContent.encryptChunkCalls)
            assertTrue(isBlobManifest(syncPort.uploadedPrimaryUrls["doc-1"]))
        }

    @Test
    fun `oversize manifest estimate seals zero chunks on the library path`() =
        runTest {
            syncPort.localFiles["file:///huge.pdf"] = byteArrayOf(1, 2, 3)
            syncPort.pendingUploadsList =
                listOf(pendingUpload(id = "x".repeat(600_000), localUri = "file:///huge.pdf"))

            val outcome = useCase("uid-1") as SyncLibraryBlobsToCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertFalse(outcome.anyMetadataUpdated)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
            assertTrue(syncPort.uploadedPrimaryUrls.isEmpty())
        }

}
