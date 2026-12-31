package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.content.blobSha3Hex
import com.browntowndev.enclave.application.port.content.decodeBlobManifest
import com.browntowndev.enclave.application.port.repository.MessageFileCloudSyncPort
import com.browntowndev.enclave.application.port.repository.PendingMessageFileUpload
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.core.testing.FakeCloudStoragePort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class SyncMessageFilesToCloudUseCaseTest {
    private val syncPort = RecordingMessageFileSyncPort()
    private val storage = FakeCloudStoragePort()
    private val crypto = FakeCryptoManagerPort().apply { isDeviceKeyAvailableValue = true }
    private val userContent = FakeUserContentPort()
    private var currentUid: String? = "uid-1"

    private fun useCase(ownerUid: String?) =
        SyncMessageFilesToCloudUseCase(
            syncPort = syncPort,
            cloudStoragePort = storage,
            cryptoManager = crypto,
            userContentPort = userContent,
            localDataOwner = LocalDataOwner(FakeSettingsPort(initial = SettingsData(localDataOwnerUid = ownerUid))),
            userIdProvider = { currentUid },
        )

    @Test
    fun `uploads raw and BASE64 content as chunk manifests under the message-file entity id`() =
        runTest {
            val rawBytes = "plain file bytes".toByteArray()
            val b64Bytes = byteArrayOf(0, 1, 2, 3, 4, 5)
            syncPort.pendingUploadsList =
                listOf(
                    PendingMessageFileUpload(
                        id = "file-1",
                        content = "plain file bytes",
                        stagingRemoteUrl = null,
                        hasRemoteUrl = false,
                    ),
                    PendingMessageFileUpload(
                        id = "file-2",
                        content = "BASE64:" + Base64.getEncoder().encodeToString(b64Bytes),
                        stagingRemoteUrl = null,
                        hasRemoteUrl = false,
                    ),
                )

            val outcome = useCase(ownerUid = "uid-1")("uid-1")

            assertEquals(SyncMessageFilesToCloudUseCase.Outcome.Completed(emptyList()), outcome)
            assertTrue(storage.objects.isEmpty())
            val first = decodeBlobManifest(syncPort.uploadedUrls["file-1"])
            assertNotNull(first)
            assertEquals("message-file-file-1", first!!.entityId)
            assertEquals(rawBytes.size.toLong(), first.totalSizeBytes)
            assertEquals(blobSha3Hex(rawBytes), first.sha3Hex)
            val second = decodeBlobManifest(syncPort.uploadedUrls["file-2"])!!
            assertEquals(blobSha3Hex(b64Bytes), second.sha3Hex)
            assertEquals(
                listOf(
                    Triple("message-file-file-1", 0, rawBytes.size),
                    Triple("message-file-file-2", 0, b64Bytes.size),
                ),
                userContent.encryptChunkCalls,
            )
        }

    @Test
    fun `aborts before any chunk encrypt when LocalDataOwner differs from signed-in uid`() =
        runTest {
            syncPort.pendingUploadsList =
                listOf(
                    PendingMessageFileUpload(id = "file-1", content = "bytes", stagingRemoteUrl = null, hasRemoteUrl = false),
                )

            val outcome = useCase(ownerUid = "other-owner")("uid-1")

            assertEquals(SyncMessageFilesToCloudUseCase.Outcome.Aborted, outcome)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
            assertTrue(syncPort.uploadedUrls.isEmpty())
        }

    @Test
    fun `mid-upload chunk failure records no manifest`() =
        runTest {
            val bytes = ByteArray(262_144 + 4) { 0x63 }
            syncPort.pendingUploadsList =
                listOf(
                    PendingMessageFileUpload(
                        id = "big-file",
                        content = "BASE64:" + Base64.getEncoder().encodeToString(bytes),
                        stagingRemoteUrl = null,
                        hasRemoteUrl = false,
                    ),
                )
            userContent.encryptChunkFailureAtIndex = 1

            val outcome = useCase(ownerUid = "uid-1")("uid-1") as SyncMessageFilesToCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertTrue(syncPort.uploadedUrls.isEmpty())
        }

    @Test
    fun `finalizes an already-recorded remote value without sealing chunks`() =
        runTest {
            syncPort.pendingUploadsList =
                listOf(
                    PendingMessageFileUpload(
                        id = "file-9",
                        content = "",
                        stagingRemoteUrl = null,
                        hasRemoteUrl = true,
                        remoteUrl = "blobmanifest:v2|message-file-file-9|0|${"a".repeat(64)}|0",
                    ),
                )

            val outcome = useCase(ownerUid = "uid-1")("uid-1")

            assertEquals(SyncMessageFilesToCloudUseCase.Outcome.Completed(emptyList()), outcome)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
            assertTrue(syncPort.uploadedUrls["file-9"]!!.startsWith("blobmanifest:v2|"))
        }

    @Test
    fun `marks unuploadable blank files failed`() =
        runTest {
            syncPort.pendingUploadsList =
                listOf(
                    PendingMessageFileUpload(id = "blank", content = "", stagingRemoteUrl = null, hasRemoteUrl = false),
                )

            val outcome = useCase(ownerUid = "uid-1")("uid-1")

            assertEquals(SyncMessageFilesToCloudUseCase.Outcome.Completed(emptyList()), outcome)
            assertEquals(listOf("blank"), syncPort.failedIds)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
        }

    private class RecordingMessageFileSyncPort : MessageFileCloudSyncPort {
        var pendingUploadsList: List<PendingMessageFileUpload> = emptyList()
        var pendingDeletionIdsList: List<String> = emptyList()
        val failedIds = mutableListOf<String>()
        val uploadedUrls = mutableMapOf<String, String>()
        val cloudDeletedIds = mutableListOf<String>()

        override suspend fun pendingUploads(): List<PendingMessageFileUpload> = pendingUploadsList

        override suspend fun pendingDeletionIds(): List<String> = pendingDeletionIdsList

        override suspend fun markFailed(id: String) {
            failedIds += id
        }

        override suspend fun markUploaded(
            id: String,
            plainRemoteUrl: String,
        ) {
            uploadedUrls[id] = plainRemoteUrl
        }

        override suspend fun markCloudDeleted(id: String) {
            cloudDeletedIds += id
        }
    }

    @Test
    fun `null LocalDataOwner proceeds with the upload when a uid is signed in`() =
        runTest {
            syncPort.pendingUploadsList =
                listOf(
                    PendingMessageFileUpload(id = "file-1", content = "bytes", stagingRemoteUrl = null, hasRemoteUrl = false),
                )

            val outcome = useCase(ownerUid = null)("uid-1")

            assertEquals(SyncMessageFilesToCloudUseCase.Outcome.Completed(emptyList()), outcome)
            assertEquals(listOf(Triple("message-file-file-1", 0, 5)), userContent.encryptChunkCalls)
            assertTrue(syncPort.uploadedUrls["file-1"]!!.startsWith("blobmanifest:v2|"))
        }

    @Test
    fun `oversize manifest estimate seals zero chunks on the message-file path`() =
        runTest {
            syncPort.pendingUploadsList =
                listOf(
                    PendingMessageFileUpload(
                        id = "x".repeat(600_000),
                        content = "bytes",
                        stagingRemoteUrl = null,
                        hasRemoteUrl = false,
                    ),
                )

            val outcome = useCase(ownerUid = "uid-1")("uid-1") as SyncMessageFilesToCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
            assertTrue(syncPort.uploadedUrls.isEmpty())
        }

    @Test
    fun `staging-only blank row is marked failed instead of re-failing as pending`() =
        runTest {
            syncPort.pendingUploadsList =
                listOf(
                    PendingMessageFileUpload(
                        id = "staged-only",
                        content = "",
                        stagingRemoteUrl = "https://storage.test/users/uid-1/files/staged-only",
                        hasRemoteUrl = false,
                    ),
                )

            val outcome = useCase(ownerUid = "uid-1")("uid-1") as SyncMessageFilesToCloudUseCase.Outcome.Completed

            assertEquals(1, outcome.failures.size)
            assertEquals(listOf("staged-only"), syncPort.failedIds)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
            assertTrue(syncPort.uploadedUrls.isEmpty())
        }

}
