package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.content.BlobChunkRef
import com.browntowndev.enclave.application.port.content.BlobIntegrityException
import com.browntowndev.enclave.application.port.content.libraryBlobEntityId
import com.browntowndev.enclave.application.port.content.libraryPreviewEntityId
import com.browntowndev.enclave.application.port.content.encryptBlobToManifest
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDownload
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeCloudStoragePort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeLibraryBlobDownloadSyncPort
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DownloadLibraryBlobsFromCloudUseCaseTest {
    private val syncPort = FakeLibraryBlobDownloadSyncPort()
    private val storage = FakeCloudStoragePort()
    private val crypto = AadValidatingCryptoManager()
    private val userContent = FakeUserContentPort()
    private var currentUid: String? = "uid-1"

    private val useCase =
        DownloadLibraryBlobsFromCloudUseCase(
            syncPort = syncPort,
            cloudStoragePort = storage,
            cryptoManager = crypto,
            userContentPort = userContent,
            userIdProvider = { currentUid },
        )

    @Test
    fun `legacy path downloads and decrypts primary and preview blobs for docgen and CAC`() =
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
                        needsPrimaryBlob = true,
                        needsPreviewBlob = true,
                        remoteUrl = "https://storage.test/users/uid-1/library/doc-1",
                        remotePreviewUrl = "https://storage.test/users/uid-1/library/doc-1/preview",
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed(emptyList()), outcome)
            assertArrayEquals(docBytes, syncPort.materializedFiles["doc-1"])
            assertArrayEquals(previewBytes, syncPort.materializedPreviews["doc-1"])
            assertTrue(userContent.decryptChunkCalls.isEmpty())
        }

    @Test
    fun `legacy path falls back to legacy null-AAD decryption for existing studio media blobs`() =
        runTest {
            val mediaBytes = byteArrayOf(1, 2, 3, 4)
            storage.objects["users/uid-1/media/m-legacy"] = crypto.encryptForTest(mediaBytes, null)
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "m-legacy",
                        sourceKind = LibrarySourceKind.STUDIO_MEDIA,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = "https://storage.test/users/uid-1/media/m-legacy",
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed(emptyList()), outcome)
            assertArrayEquals(mediaBytes, syncPort.materializedFiles["m-legacy"])
        }

    @Test
    fun `chunked manifest downloads decrypts in order and materializes verified bytes`() =
        runTest {
            val docBytes = "chunked pdf bytes".toByteArray()
            val previewBytes = "chunked preview".toByteArray()
            val primaryManifest = userContent.encryptBlobToManifest(libraryBlobEntityId("doc-1"), docBytes).encode()
            val previewManifest = userContent.encryptBlobToManifest(libraryPreviewEntityId("doc-1"), previewBytes).encode()
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = true,
                        remoteUrl = primaryManifest,
                        remotePreviewUrl = previewManifest,
                    ),
                )

            val outcome = useCase("uid-1")

            assertEquals(DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed(emptyList()), outcome)
            assertArrayEquals(docBytes, syncPort.materializedFiles["doc-1"])
            assertArrayEquals(previewBytes, syncPort.materializedPreviews["doc-1"])
            assertEquals(
                listOf("library-blob-doc-1" to 0, "library-preview-doc-1" to 0),
                userContent.decryptChunkCalls,
            )
            assertFalse(primaryManifest.contains("PCENC"))
            assertFalse(previewManifest.contains("PCENC"))
            assertTrue(storage.objects.isEmpty())
        }

    @Test
    fun `same-index chunk from another blob version fails closed with no cache write`() =
        runTest {
            val original = "version one bytes".toByteArray()
            val manifest = userContent.encryptBlobToManifest(libraryBlobEntityId("doc-1"), original)
            // A different blob version sealed under the same entity id/index:
            // the chunk AAD still decrypts, so only the manifest hash catches it.
            val otherVersion = userContent.encryptChunk(libraryBlobEntityId("doc-1"), 0, "version two bytes".toByteArray())
            val tampered =
                manifest.copy(
                    chunks =
                        listOf(
                            BlobChunkRef(
                                index = 0,
                                chunkHashSha3Hex = otherVersion.chunkHashSha3Hex,
                            ),
                        ),
                )
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = tampered.encode(),
                    ),
                )

            val outcome = useCase("uid-1") as DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertTrue(outcome.failures.single() is BlobIntegrityException)
            assertTrue(syncPort.materializedFiles.isEmpty())
        }

    @Test
    fun `corrupted manifest hash fails closed with no cache write`() =
        runTest {
            val original = "integrity matters".toByteArray()
            val manifest = userContent.encryptBlobToManifest(libraryBlobEntityId("doc-1"), original)
            val corruptedSha = "0".repeat(64)
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = manifest.copy(sha3Hex = corruptedSha).encode(),
                    ),
                )

            val outcome = useCase("uid-1") as DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertTrue(outcome.failures.single() is BlobIntegrityException)
            assertTrue(syncPort.materializedFiles.isEmpty())
        }

    @Test
    fun `mid-download decrypt failure leaves no cache file`() =
        runTest {
            val manifest = userContent.encryptBlobToManifest(libraryBlobEntityId("doc-1"), "bytes".toByteArray())
            userContent.decryptChunkFailure = IllegalStateException("transport down")
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = manifest.encode(),
                    ),
                )

            val outcome = useCase("uid-1") as DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertTrue(syncPort.materializedFiles.isEmpty())
        }

    @Test
    fun `malformed manifest fails closed instead of falling back to legacy storage`() =
        runTest {
            storage.objects["users/uid-1/library/doc-1"] = byteArrayOf(1, 2, 3)
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = "blobmanifest:v1|not-a-real-manifest",
                    ),
                )

            val outcome = useCase("uid-1") as DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertTrue(syncPort.materializedFiles.isEmpty())
            assertTrue(userContent.decryptChunkCalls.isEmpty())
        }

    @Test
    fun `entity with neither manifest nor legacy state fails closed`() =
        runTest {
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = null,
                    ),
                )

            val outcome = useCase("uid-1") as DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertTrue(syncPort.materializedFiles.isEmpty())
            assertTrue(userContent.decryptChunkCalls.isEmpty())
        }

    @Test
    fun `isolates legacy preview failure so primary blob still materializes`() =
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
                        needsPrimaryBlob = true,
                        needsPreviewBlob = true,
                        remoteUrl = "https://storage.test/users/uid-1/library/cac-1",
                        remotePreviewUrl = "https://storage.test/users/uid-1/library/cac-1/preview",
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
            crypto.isDeviceKeyAvailableValue = false
            assertEquals(DownloadLibraryBlobsFromCloudUseCase.Outcome.Locked, useCase("uid-1"))

            crypto.isDeviceKeyAvailableValue = true
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = "https://storage.test/users/uid-1/library/doc-1",
                    ),
                )
            currentUid = "other-user"
            assertEquals(DownloadLibraryBlobsFromCloudUseCase.Outcome.Aborted, useCase("uid-1"))
        }

    @Test
    fun `manifest sealed for another item fails closed before any decrypt`() =
        runTest {
            val manifestForDoc2 = userContent.encryptBlobToManifest(libraryBlobEntityId("doc-2"), "doc two".toByteArray()).encode()
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = manifestForDoc2,
                    ),
                )

            val outcome = useCase("uid-1") as DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertTrue(outcome.failures.single() is BlobIntegrityException)
            assertTrue(syncPort.materializedFiles.isEmpty())
            assertTrue(userContent.decryptChunkCalls.isEmpty())
        }

    @Test
    fun `primary and preview manifests swapped into each other's slots fail closed`() =
        runTest {
            val primaryManifest = userContent.encryptBlobToManifest(libraryBlobEntityId("doc-1"), "primary".toByteArray()).encode()
            val previewManifest = userContent.encryptBlobToManifest(libraryPreviewEntityId("doc-1"), "preview".toByteArray()).encode()
            syncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = true,
                        remoteUrl = previewManifest,
                        remotePreviewUrl = primaryManifest,
                    ),
                )

            val outcome = useCase("uid-1") as DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed

            assertEquals(2, outcome.failures.size)
            assertTrue(outcome.failures.all { it is BlobIntegrityException })
            assertTrue(syncPort.materializedFiles.isEmpty())
            assertTrue(syncPort.materializedPreviews.isEmpty())
            assertTrue(userContent.decryptChunkCalls.isEmpty())
        }

    private class AadValidatingCryptoManager : CryptoManagerPort by FakeCryptoManagerPort() {
        var isDeviceKeyAvailableValue: Boolean = true

        override fun isDeviceKeyAvailable(): Boolean = isDeviceKeyAvailableValue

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
