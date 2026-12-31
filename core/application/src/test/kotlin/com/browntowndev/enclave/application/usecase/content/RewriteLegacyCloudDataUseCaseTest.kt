package com.browntowndev.enclave.application.usecase.content

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.content.LEGACY_REWRITE_OPERATION
import com.browntowndev.enclave.application.port.content.UserContentEnrollResult
import com.browntowndev.enclave.application.port.content.isBlobManifest
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDownload
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.application.usecase.sync.DownloadLibraryBlobsFromCloudUseCase
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeCloudStoragePort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeLegacyCloudDocRewritePort
import com.browntowndev.enclave.core.testing.FakeLibraryBlobDownloadSyncPort
import com.browntowndev.enclave.core.testing.FakeLibraryBlobUploadSyncPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Startup legacy rewrite (ENC-1389): fail-open, owner-gated, idempotent per sign-in. */
class RewriteLegacyCloudDataUseCaseTest {
    private val authenticated = AuthState.Authenticated(UserProfile("uid-1", "User", "u@example.com", null))

    private val authManager = FakeAuthManager(authenticated)
    private val userContent = FakeUserContentPort()
    private val docPort = FakeLegacyCloudDocRewritePort()
    private val downloadSyncPort = FakeLibraryBlobDownloadSyncPort()
    private val uploadSyncPort = FakeLibraryBlobUploadSyncPort()
    private val storage = FakeCloudStoragePort()
    private val crypto = AadTaggingCrypto()
    private val telemetry = FakeTelemetry()
    private var accountSwitch = false

    private val localDataOwner =
        object : LocalDataOwner(FakeSettingsPort()) {
            override suspend fun isAccountSwitch(signedInUid: String): Boolean = accountSwitch
        }

    private val useCase =
        RewriteLegacyCloudDataUseCase(
            authManager = authManager,
            userContentPort = userContent,
            docRewritePort = docPort,
            downloadSyncPort = downloadSyncPort,
            uploadSyncPort = uploadSyncPort,
            cloudStoragePort = storage,
            cryptoManager = crypto,
            localDataOwner = localDataOwner,
            telemetry = telemetry,
            clock = TestClock(),
        )

    @Test
    fun `legacy blobs convert to manifests and later download through the chunk path`() =
        runTest {
            val docBytes = "pdf-bytes".toByteArray()
            val previewBytes = "preview-png".toByteArray()
            storage.objects["users/uid-1/library/doc-1"] =
                crypto.encryptForTest(docBytes, VaultAadContexts.cloudBlob("LibraryItemEntity", "doc-1"))
            storage.objects["users/uid-1/library/doc-1/preview"] =
                crypto.encryptForTest(previewBytes, VaultAadContexts.cloudBlob("LibraryItemPreview", "doc-1"))
            downloadSyncPort.pendingDownloadsList =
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

            useCase.onSignedIn("uid-1")

            val primaryManifest = uploadSyncPort.uploadedPrimaryUrls.getValue("doc-1")
            val previewManifest = uploadSyncPort.uploadedPreviewUrls.getValue("doc-1")
            assertTrue(isBlobManifest(primaryManifest))
            assertTrue(isBlobManifest(previewManifest))
            // Orphan-safe: the legacy Storage objects are NOT deleted here.
            assertTrue(storage.objects.containsKey("users/uid-1/library/doc-1"))
            assertTrue(storage.objects.containsKey("users/uid-1/library/doc-1/preview"))
            assertEquals(1, docPort.callCount)

            // Subsequent download uses the chunk path and materializes bytes.
            downloadSyncPort.pendingDownloadsList =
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
            val download =
                DownloadLibraryBlobsFromCloudUseCase(downloadSyncPort, crypto, userContent) { "uid-1" }
            val outcome = download("uid-1")

            assertEquals(DownloadLibraryBlobsFromCloudUseCase.Outcome.Completed(emptyList()), outcome)
            assertArrayEquals(docBytes, downloadSyncPort.materializedFiles["doc-1"])
            assertArrayEquals(previewBytes, downloadSyncPort.materializedPreviews["doc-1"])
        }

    @Test
    fun `pre-AAD null-AAD legacy blob converts through the rewrite fallback`() =
        runTest {
            storage.objects["users/uid-1/media/m-legacy"] = crypto.encryptForTest(byteArrayOf(1, 2, 3), null)
            downloadSyncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "m-legacy",
                        sourceKind = LibrarySourceKind.STUDIO_MEDIA,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = "https://storage.test/users/uid-1/media/m-legacy",
                    ),
                )

            useCase.onSignedIn("uid-1")

            assertTrue(isBlobManifest(uploadSyncPort.uploadedPrimaryUrls.getValue("m-legacy")))
            assertTrue(storage.objects.containsKey("users/uid-1/media/m-legacy"))
        }

    @Test
    fun `undecryptable blob is contained while other blobs convert`() =
        runTest {
            storage.objects["users/uid-1/library/good"] =
                crypto.encryptForTest("good".toByteArray(), VaultAadContexts.cloudBlob("LibraryItemEntity", "good"))
            storage.objects["users/uid-1/library/bad"] = byteArrayOf(0x7F, 0x7F)
            downloadSyncPort.pendingDownloadsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "bad",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = "https://storage.test/users/uid-1/library/bad",
                    ),
                    PendingLibraryBlobDownload(
                        id = "good",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = "https://storage.test/users/uid-1/library/good",
                    ),
                )

            useCase.onSignedIn("uid-1")

            assertTrue(isBlobManifest(uploadSyncPort.uploadedPrimaryUrls.getValue("good")))
            assertFalse(uploadSyncPort.uploadedPrimaryUrls.containsKey("bad"))
            val outcomes = telemetry.emittedOperationOutcomes.filter { it.operationName.value == LEGACY_REWRITE_OPERATION }
            assertEquals(1, outcomes.size)
            assertEquals(OperationOutcomeKind.FAILURE, outcomes.single().outcome)
        }

    @Test
    fun `owner mismatch aborts before any encrypt side effect`() =
        runTest {
            accountSwitch = true

            useCase.onSignedIn("uid-1")

            assertEquals(0, docPort.callCount)
            assertEquals(0, userContent.encryptCallCount)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
            assertEquals(0, userContent.enrollCallCount)
        }

    @Test
    fun `enroll failure skips the pass and records a bounded failure`() =
        runTest {
            userContent.enrollResult =
                UserContentEnrollResult.Failed(errorType = OperationErrorType.HTTP_5XX, httpStatus = 503)

            useCase.onSignedIn("uid-1")

            assertEquals(0, docPort.callCount)
            val outcomes = telemetry.emittedOperationOutcomes.filter { it.operationName.value == LEGACY_REWRITE_OPERATION }
            assertEquals(1, outcomes.size)
            assertEquals(OperationOutcomeKind.FAILURE, outcomes.single().outcome)
            assertEquals(OperationErrorType.HTTP_5XX, outcomes.single().errorType)
        }

    @Test
    fun `repeated sign-in signal for same uid runs the pass once`() =
        runTest {
            useCase.onSignedIn("uid-1")
            useCase.onSignedIn("uid-1")

            assertEquals(1, docPort.callCount)
            val outcomes = telemetry.emittedOperationOutcomes.filter { it.operationName.value == LEGACY_REWRITE_OPERATION }
            assertEquals(1, outcomes.size)
            assertEquals(OperationOutcomeKind.SUCCESS, outcomes.single().outcome)
        }

    @Test
    fun `legacy candidate with local file present converts via candidate enumeration`() =
        runTest {
            storage.objects["users/uid-1/library/doc-local"] =
                crypto.encryptForTest("local-bytes".toByteArray(), VaultAadContexts.cloudBlob("LibraryItemEntity", "doc-local"))
            // Local file already landed: the row is a legacy candidate even
            // though pendingDownloads (download path) stays empty.
            downloadSyncPort.legacyBlobCandidateRowsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-local",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = "https://storage.test/users/uid-1/library/doc-local",
                    ),
                )
            downloadSyncPort.pendingDownloadsList = emptyList()

            useCase.onSignedIn("uid-1")

            assertTrue(isBlobManifest(uploadSyncPort.uploadedPrimaryUrls.getValue("doc-local")))
            assertTrue(storage.objects.containsKey("users/uid-1/library/doc-local"))
            assertEquals(0, downloadSyncPort.pendingDownloadsCallCount)
            assertEquals(1, downloadSyncPort.legacyBlobCandidateRowsCallCount)
        }

    @Test
    fun `owner mismatch leaves legacy blobs untouched with no encrypt or manifest`() =
        runTest {
            accountSwitch = true
            storage.objects["users/uid-1/library/doc-1"] =
                crypto.encryptForTest("pdf".toByteArray(), VaultAadContexts.cloudBlob("LibraryItemEntity", "doc-1"))
            downloadSyncPort.legacyBlobCandidateRowsList =
                listOf(
                    PendingLibraryBlobDownload(
                        id = "doc-1",
                        sourceKind = LibrarySourceKind.DOCGEN,
                        needsPrimaryBlob = true,
                        needsPreviewBlob = false,
                        remoteUrl = "https://storage.test/users/uid-1/library/doc-1",
                    ),
                )

            useCase.onSignedIn("uid-1")

            assertEquals(0, docPort.callCount)
            assertEquals(0, userContent.enrollCallCount)
            assertEquals(0, userContent.encryptCallCount)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
            assertTrue(uploadSyncPort.uploadedPrimaryUrls.isEmpty())
            assertTrue(storage.objects.containsKey("users/uid-1/library/doc-1"))
        }

    @Test
    fun `doc rewrite port failure fails open with a recorded failure outcome`() =
        runTest {
            docPort.failure = RuntimeException("scan exploded")

            // Fail-open: the call returns normally and records one failure.
            useCase.onSignedIn("uid-1")

            assertEquals(1, docPort.callCount)
            val outcomes = telemetry.emittedOperationOutcomes.filter { it.operationName.value == LEGACY_REWRITE_OPERATION }
            assertEquals(1, outcomes.size)
            assertEquals(OperationOutcomeKind.FAILURE, outcomes.single().outcome)
            assertEquals(OperationErrorType.UNKNOWN, outcomes.single().errorType)
        }

    /** AAD-tagging byte fake: header carries the AAD so wrong-AAD decrypts fail. */
    private class AadTaggingCrypto : CryptoManagerPort by FakeCryptoManagerPort() {
        override fun isDeviceKeyAvailable(): Boolean = true

        fun encryptForTest(
            plaintext: ByteArray,
            aad: ByteArray?,
        ): ByteArray {
            val tag = (aad ?: ByteArray(0)).size.toByte()
            return byteArrayOf(tag) + (aad ?: ByteArray(0)) + plaintext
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
