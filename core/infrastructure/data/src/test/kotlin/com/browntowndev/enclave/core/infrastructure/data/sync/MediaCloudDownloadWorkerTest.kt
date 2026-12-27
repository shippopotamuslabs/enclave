@file:Suppress("ForbiddenMockKInTests") // FirebaseStorage/StorageReference are Firebase SDK types kept as mocks; all Enclave-owned collaborators use :core:support:testing fakes.

package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobDownload
import com.browntowndev.enclave.application.usecase.sync.DownloadLibraryBlobsFromCloudUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeLibraryCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageReference
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class MediaCloudDownloadWorkerTest {
    private lateinit var context: Context
    private val syncPort = FakeLibraryCloudSyncPort()
    private val storage = mockk<FirebaseStorage>(relaxed = true)
    private val loggingPort = FakeLoggingPort()
    private val telemetryEventPort = FakeTelemetryEventPort()
    private val cryptoManager = FakeCryptoManagerPort()
    private val userIdProvider = { "user123" }

    private lateinit var worker: MediaCloudDownloadWorker

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        cryptoManager.hasCachedKeyValue = true
        worker =
            TestListenableWorkerBuilder<MediaCloudDownloadWorker>(context)
                .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user123"))
                .setWorkerFactory(MediaCloudDownloadWorkerFactory())
                .build()
    }

    @Test
    fun `doWork returns failure when origin UID mismatches current user`() =
        runBlocking {
            val mismatchedWorker =
                TestListenableWorkerBuilder<MediaCloudDownloadWorker>(context)
                    .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "other-user"))
                    .setWorkerFactory(MediaCloudDownloadWorkerFactory())
                    .build()

            val result = mismatchedWorker.doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            verify(exactly = 0) { storage.reference }
        }

    private fun pendingItem(
        id: String,
        sourceKind: LibrarySourceKind = LibrarySourceKind.STUDIO_MEDIA,
        mimeType: String = "image/png",
        needsPreview: Boolean = false,
    ) = PendingLibraryBlobDownload(
        id = id,
        sourceKind = sourceKind,
        mimeType = mimeType,
        mediaType = if (sourceKind == LibrarySourceKind.STUDIO_MEDIA) "IMAGE" else null,
        needsPrimaryBlob = true,
        needsPreviewBlob = needsPreview,
    )

    @Test
    fun `doWork downloads decrypts and materializes pending media`() =
        runBlocking {
            val mediaId = "media1"
            val encrypted = byteArrayOf(1, 2, 3)
            val decrypted = byteArrayOf(9, 8, 7)
            syncPort.pendingDownloadsList = listOf(pendingItem(mediaId))

            val storageRef = mockk<StorageReference>(relaxed = true)
            every { storage.reference.child("users/user123/media/$mediaId") } returns storageRef
            every { storageRef.getBytes(any()) } returns Tasks.forResult(encrypted)
            cryptoManager.decryptBytesResult = Result.success(decrypted)

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("media.cloud.download", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            assertArrayEquals(decrypted, syncPort.materializedFiles[mediaId])
            assertEquals(1, cryptoManager.decryptBytesCalls.size)
        }

    @Test
    fun `doWork downloads decrypts and materializes pending document and preview`() =
        runBlocking {
            val docId = "doc1"
            val encryptedDoc = byteArrayOf(11, 12, 13)
            val decryptedDoc = byteArrayOf(21, 22, 23)
            syncPort.pendingDownloadsList =
                listOf(pendingItem(docId, sourceKind = LibrarySourceKind.DOCGEN, mimeType = "application/pdf", needsPreview = true))

            val docRef = mockk<StorageReference>(relaxed = true)
            val previewRef = mockk<StorageReference>(relaxed = true)
            every { storage.reference.child("users/user123/library/$docId") } returns docRef
            every { storage.reference.child("users/user123/library/$docId/preview") } returns previewRef
            every { docRef.getBytes(any()) } returns Tasks.forResult(encryptedDoc)
            every { previewRef.getBytes(any()) } returns Tasks.forResult(encryptedDoc)
            cryptoManager.decryptBytesResult = Result.success(decryptedDoc)

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertArrayEquals(decryptedDoc, syncPort.materializedFiles[docId])
            assertArrayEquals(decryptedDoc, syncPort.materializedPreviews[docId])
        }

    @Test
    fun `doWork returns success without touching storage when nothing pending`() =
        runBlocking {
            syncPort.pendingDownloadsList = emptyList()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            verify(exactly = 0) { storage.reference }
        }

    @Test
    fun `doWork returns failure when download is not authorized`() =
        runBlocking {
            val mediaId = "media-denied"
            syncPort.pendingDownloadsList = listOf(pendingItem(mediaId))

            val storageRef = mockk<StorageReference>(relaxed = true)
            every { storage.reference.child("users/user123/media/$mediaId") } returns storageRef
            every { storageRef.getBytes(any()) } returns Tasks.forException(storageNotAuthorized())

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("media.cloud.download", outcome.operationName.value)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
            assertEquals(true, outcome.isTerminal)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            assertTrue(syncPort.materializedFiles.isEmpty())
        }

    @Test
    fun `doWork retries when download fails transiently`() =
        runBlocking {
            val mediaId = "media-transient"
            syncPort.pendingDownloadsList = listOf(pendingItem(mediaId))

            val storageRef = mockk<StorageReference>(relaxed = true)
            every { storage.reference.child("users/user123/media/$mediaId") } returns storageRef
            every { storageRef.getBytes(any()) } returns Tasks.forException(RuntimeException("connection reset"))

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("media.cloud.download", outcome.operationName.value)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            assertTrue(syncPort.materializedFiles.isEmpty())
        }

    private fun storageNotAuthorized(): StorageException {
        val exception = mockk<StorageException>()
        every { exception.errorCode } returns StorageException.ERROR_NOT_AUTHORIZED
        every { exception.cause } returns null
        return exception
    }

    @Test
    fun `doWork retries when vault is locked`() =
        runBlocking {
            cryptoManager.hasCachedKeyValue = false

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            assertEquals(0, syncPort.pendingDownloadsCallCount)
        }

    @Test
    fun `doWork retries when decryption fails`() =
        runBlocking {
            val mediaId = "media2"
            val encrypted = byteArrayOf(4, 5, 6)
            syncPort.pendingDownloadsList = listOf(pendingItem(mediaId))

            val storageRef = mockk<StorageReference>(relaxed = true)
            every { storage.reference.child("users/user123/media/$mediaId") } returns storageRef
            every { storageRef.getBytes(any()) } returns Tasks.forResult(encrypted)
            cryptoManager.decryptBytesResult = Result.failure(RuntimeException("bad key"))

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            assertTrue(syncPort.materializedFiles.isEmpty())
        }

    private inner class MediaCloudDownloadWorkerFactory : androidx.work.WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker =
            MediaCloudDownloadWorker(
                appContext,
                workerParameters,
                DownloadLibraryBlobsFromCloudUseCase(
                    syncPort,
                    FirebaseCloudStorageAdapter(storage, loggingPort),
                    cryptoManager,
                    userIdProvider,
                ),
                loggingPort,
                userIdProvider,
                EmitOperationOutcomeUseCase(telemetryEventPort),
                SystemClock(),
            )
    }
}
