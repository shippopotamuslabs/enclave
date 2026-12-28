@file:Suppress("ForbiddenMockKInTests") // FirebaseStorage/StorageReference are Firebase SDK types kept as mocks; all Enclave-owned collaborators use real DAOs and :core:support:testing fakes.

package com.browntowndev.enclave.core.infrastructure.data.sync

import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.sync.SyncLibraryBlobsToCloudUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseExtension
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseTest
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.repository.testSensitiveSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.StorageReference
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.concurrent.Executor

@ExtendWith(RobolectricExtension::class, InMemoryEnclaveDatabaseExtension::class)
@Tag("slow")
class MediaCloudSyncWorkerTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var context: Context
    private lateinit var database: EnclaveDatabase
    private val storage = mockk<FirebaseStorage>(relaxed = true)
    private val loggingPort = FakeLoggingPort()
    private val telemetryEventPort = FakeTelemetryEventPort()
    private val cryptoManager = FakeCryptoManagerPort()
    private val localEncryption = FakeLocalDataEncryptionService()
    private val userIdProvider = { "user123" }
    private lateinit var syncTrigger: CloudSyncTrigger

    private lateinit var worker: MediaCloudSyncWorker

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val config =
            Configuration
                .Builder()
                .setTaskExecutor(
                    androidx.work.impl.utils
                        .SynchronousExecutor(),
                ).setExecutor(Executor { })
                .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        syncTrigger =
            CloudSyncTrigger(
                WorkManager.getInstance(context),
                loggingPort,
                FakeEntitlementPort(EntitlementState.Entitled()),
                SyncExpectedFailureEmitter(EmitOperationOutcomeUseCase(telemetryEventPort), loggingPort, SystemClock(), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)),
                CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                userIdProvider = userIdProvider,
            )
        database =
            currentInMemoryEnclaveDatabase()
        cryptoManager.hasCachedKeyValue = true
        worker =
            TestListenableWorkerBuilder<MediaCloudSyncWorker>(context)
                .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user123"))
                .setWorkerFactory(MediaCloudSyncWorkerFactory())
                .build()
    }

    @Test
    fun `doWork recovers from stagingRemoteUrl if present`() =
        runBlocking {
            // Arrange
            val mediaId = "media1"
            val stagingUrl = "https://firebasestorage.googleapis.com/v0/b/bucket/o/users%2Fuser123%2Fmedia%2Fmedia1?alt=media"
            val media =
                LibraryItemEntity(
                    id = mediaId,
                    title = "test",
                    mimeType = "image/jpeg",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    syncStatus = "PENDING_UPLOAD",
                    localUri = "file:///tmp/media1.jpg",
                    prompt = "test",
                    mediaType = "IMAGE",
                    stagingRemoteUrl = "PCENC:v1:aes-gcm:$stagingUrl",
                )
            database.libraryItemDao().insertItem(media)

            val storageRef = mockk<StorageReference>(relaxed = true)
            val metadata = StorageMetadata.Builder().build()

            every { storage.reference.child("users/user123/media/$mediaId") } returns storageRef
            every { storageRef.metadata } returns Tasks.forResult(metadata)
            every { storageRef.downloadUrl } returns Tasks.forResult(android.net.Uri.parse(stagingUrl))

            // Act
            val result = worker.doWork()

            // Assert
            assertEquals(ListenableWorker.Result.success(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("media.cloud.sync", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            // We did NOT try to read the file or encrypt it (the recovered URL is used as-is)
            assertTrue(cryptoManager.encryptBytesCalls.isEmpty())
            // We did NOT try to upload
            verify(exactly = 0) { storageRef.putBytes(any()) }
            // It was marked uploaded with the recovered URL and the staging URL cleared
            val stored = database.libraryItemDao().getItemById(mediaId)
            assertEquals("PCENC:v1:aes-gcm:$stagingUrl", stored?.remoteUrl)
            assertEquals("UPLOADED", stored?.syncStatus)
            assertNull(stored?.stagingRemoteUrl)
        }

    @Test
    fun `doWork returns failure when upload is not authorized`() =
        runBlocking {
            // Arrange: a pending upload whose putBytes hits the subscription gate.
            val mediaFile =
                kotlin.io.path
                    .createTempFile(suffix = ".jpg")
                    .toFile()
            mediaFile.writeBytes(byteArrayOf(1, 2, 3))
            mediaFile.deleteOnExit()
            val mediaId = "media-denied"
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = mediaId,
                    title = "test",
                    mimeType = "image/jpeg",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    syncStatus = "PENDING_UPLOAD",
                    localUri = "file://${mediaFile.absolutePath}",
                    prompt = "test",
                    mediaType = "IMAGE",
                ),
            )

            val storageRef = mockk<StorageReference>(relaxed = true)
            every { storage.reference.child("users/user123/media/$mediaId") } returns storageRef
            every { storageRef.putBytes(any()) } throws storageNotAuthorized()

            // Act
            val result = worker.doWork()

            // Assert: terminal failure, no retry churn.
            assertEquals(ListenableWorker.Result.failure(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("media.cloud.sync", outcome.operationName.value)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
            assertEquals(true, outcome.isTerminal)
            assertEquals(1, loggingPort.exceptionalCalls.size)
        }

    @Test
    fun `doWork returns retry when upload fails transiently`() =
        runBlocking {
            // Arrange: a pending upload whose putBytes fails with a transient error.
            val mediaFile =
                kotlin.io.path
                    .createTempFile(suffix = ".jpg")
                    .toFile()
            mediaFile.writeBytes(byteArrayOf(4, 5, 6))
            mediaFile.deleteOnExit()
            val mediaId = "media-transient"
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = mediaId,
                    title = "test",
                    mimeType = "image/jpeg",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    syncStatus = "PENDING_UPLOAD",
                    localUri = "file://${mediaFile.absolutePath}",
                    prompt = "test",
                    mediaType = "IMAGE",
                ),
            )

            val storageRef = mockk<StorageReference>(relaxed = true)
            every { storage.reference.child("users/user123/media/$mediaId") } returns storageRef
            every { storageRef.putBytes(any()) } throws RuntimeException("connection reset")

            // Act
            val result = worker.doWork()

            // Assert: transient errors keep the retry behavior.
            assertEquals(ListenableWorker.Result.retry(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("media.cloud.sync", outcome.operationName.value)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `doWork returns failure when origin UID mismatches current user`() =
        runBlocking {
            val mediaId = "media-mismatch"
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = mediaId,
                    title = "test",
                    mimeType = "image/jpeg",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    syncStatus = "PENDING_UPLOAD",
                    localUri = "file:///tmp/media.jpg",
                    prompt = "test",
                    mediaType = "IMAGE",
                    deleted = true,
                    pendingSync = 1,
                ),
            )
            val mismatchedWorker =
                TestListenableWorkerBuilder<MediaCloudSyncWorker>(context)
                    .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "other-user"))
                    .setWorkerFactory(MediaCloudSyncWorkerFactory())
                    .build()

            val result = mismatchedWorker.doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            verify(exactly = 0) { storage.reference }
        }

    @Test
    fun `doWork retries without deleting cloud media when vault is locked`() =
        runBlocking {
            cryptoManager.hasCachedKeyValue = false
            val mediaId = "media-locked-del"
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = mediaId,
                    title = "test",
                    mimeType = "image/jpeg",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    syncStatus = "PENDING_UPLOAD",
                    localUri = "file:///tmp/media.jpg",
                    prompt = "test",
                    mediaType = "IMAGE",
                    deleted = true,
                    pendingSync = 1,
                ),
            )

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("media.cloud.sync", outcome.operationName.value)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            verify(exactly = 0) { storage.reference }
        }

    @Test
    fun `doWork uploads newly saved media whose mediaUri is encrypted at rest`() =
        runBlocking {
            // Arrange: exactly what StudioRepositoryImpl.saveMedia persists — the
            // whole row encrypted, mediaUri included (ENC-635).
            val mediaFile =
                kotlin.io.path
                    .createTempFile(suffix = ".jpg")
                    .toFile()
            mediaFile.deleteOnExit()
            EncryptedMediaFileStore(cryptoManager).writeEncryptedOrThrow(mediaFile, byteArrayOf(9, 8, 7))
            val mediaId = "media-encrypted"
            val healer = testSensitiveSelfHealer(localEncryption)
            database.libraryItemDao().insertItem(
                SensitiveEntityFieldEncryptors.encrypt(
                    LibraryItemEntity(
                        id = mediaId,
                        title = "test",
                        mimeType = "image/jpeg",
                        segment = "MEDIA",
                        sourceKind = "STUDIO_MEDIA",
                        syncStatus = "PENDING_UPLOAD",
                        localUri = "file://${mediaFile.absolutePath}",
                        prompt = "test",
                        mediaType = "IMAGE",
                    ),
                    healer,
                ),
            )
            val storageRef = mockk<StorageReference>(relaxed = true)
            val uploadTask = mockk<com.google.firebase.storage.UploadTask>(relaxed = true)
            every { storage.reference.child("users/user123/media/$mediaId") } returns storageRef
            every { storageRef.putBytes(any()) } returns uploadTask
            every { uploadTask.isComplete } returns true
            every { uploadTask.isSuccessful } returns true
            every { uploadTask.exception } returns null
            every { uploadTask.result } returns mockk(relaxed = true)
            every { storageRef.downloadUrl } returns Tasks.forResult(android.net.Uri.parse("https://example.com/media"))

            // Act
            val result = worker.doWork()

            // Assert
            assertEquals(ListenableWorker.Result.success(), result)
            verify(exactly = 1) { storageRef.putBytes(any()) }
            assertEquals("UPLOADED", database.libraryItemDao().getItemById(mediaId)?.syncStatus)
        }

    @Test
    fun `doWork surfaces missing local file instead of reporting success`() =
        runBlocking {
            val mediaId = "media-missing-file"
            val healer = testSensitiveSelfHealer(localEncryption)
            database.libraryItemDao().insertItem(
                SensitiveEntityFieldEncryptors.encrypt(
                    LibraryItemEntity(
                        id = mediaId,
                        title = "test",
                        mimeType = "image/jpeg",
                        segment = "MEDIA",
                        sourceKind = "STUDIO_MEDIA",
                        syncStatus = "PENDING_UPLOAD",
                        localUri = "file:///nonexistent/definitely-missing.jpg",
                        prompt = "test",
                        mediaType = "IMAGE",
                    ),
                    healer,
                ),
            )

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            assertEquals("FAILED", database.libraryItemDao().getItemById(mediaId)?.syncStatus)
        }

    @Test
    fun `doWork recovers previously failed upload when local file exists`() =
        runBlocking {
            val mediaFile =
                kotlin.io.path
                    .createTempFile(suffix = ".jpg")
                    .toFile()
            mediaFile.deleteOnExit()
            EncryptedMediaFileStore(cryptoManager).writeEncryptedOrThrow(mediaFile, byteArrayOf(1, 2, 3))
            val mediaId = "media-failed-recover"
            val healer = testSensitiveSelfHealer(localEncryption)
            database.libraryItemDao().insertItem(
                SensitiveEntityFieldEncryptors.encrypt(
                    LibraryItemEntity(
                        id = mediaId,
                        title = "test",
                        mimeType = "image/jpeg",
                        segment = "MEDIA",
                        sourceKind = "STUDIO_MEDIA",
                        localUri = "file://${mediaFile.absolutePath}",
                        prompt = "test",
                        mediaType = "IMAGE",
                        syncStatus = "FAILED",
                    ),
                    healer,
                ),
            )
            val storageRef = mockk<StorageReference>(relaxed = true)
            val uploadTask = mockk<com.google.firebase.storage.UploadTask>(relaxed = true)
            every { storage.reference.child("users/user123/media/$mediaId") } returns storageRef
            every { storageRef.putBytes(any()) } returns uploadTask
            every { uploadTask.isComplete } returns true
            every { uploadTask.isSuccessful } returns true
            every { uploadTask.exception } returns null
            every { uploadTask.result } returns mockk(relaxed = true)
            every { storageRef.downloadUrl } returns Tasks.forResult(android.net.Uri.parse("https://example.com/media"))

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals("UPLOADED", database.libraryItemDao().getItemById(mediaId)?.syncStatus)
        }

    @Test
    fun `doWork triggers metadata sync when primary uploads and preview is missing`() =
        runBlocking {
            val docFile =
                kotlin.io.path
                    .createTempFile(suffix = ".pdf")
                    .toFile()
            docFile.deleteOnExit()
            EncryptedMediaFileStore(cryptoManager).writeEncryptedOrThrow(docFile, byteArrayOf(1, 2, 3))
            val docId = "doc-missing-preview"
            val healer = testSensitiveSelfHealer(localEncryption)
            database.libraryItemDao().insertItem(
                SensitiveEntityFieldEncryptors.encrypt(
                    LibraryItemEntity(
                        id = docId,
                        title = "Report",
                        mimeType = "application/pdf",
                        segment = "DOCUMENTS",
                        sourceKind = "DOCGEN",
                        localUri = "file://${docFile.absolutePath}",
                        previewUri = "file:///nonexistent/missing-preview.png",
                        syncStatus = "PENDING_UPLOAD",
                    ),
                    healer,
                ),
            )
            val storageRef = mockk<StorageReference>(relaxed = true)
            val uploadTask = mockk<com.google.firebase.storage.UploadTask>(relaxed = true)
            every { storage.reference.child("users/user123/library/$docId") } returns storageRef
            every { storageRef.putBytes(any()) } returns uploadTask
            every { uploadTask.isComplete } returns true
            every { uploadTask.isSuccessful } returns true
            every { uploadTask.exception } returns null
            every { uploadTask.result } returns mockk(relaxed = true)
            every { storageRef.downloadUrl } returns Tasks.forResult(android.net.Uri.parse("https://example.com/doc"))

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            assertEquals("UPLOADED", database.libraryItemDao().getItemById(docId)?.syncStatus)
            assertEquals(1, database.libraryItemDao().getItemById(docId)?.pendingSync)
            val enqueued =
                WorkManager
                    .getInstance(context)
                    .getWorkInfosForUniqueWork(CloudSyncTrigger.WORK_SYNC)
                    .get()
            assertTrue(enqueued.isNotEmpty())
        }

    private fun storageNotAuthorized(): StorageException {
        val exception = mockk<StorageException>()
        every { exception.errorCode } returns StorageException.ERROR_NOT_AUTHORIZED
        every { exception.cause } returns null
        return exception
    }

    private inner class MediaCloudSyncWorkerFactory : androidx.work.WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker =
            MediaCloudSyncWorker(
                appContext,
                workerParameters,
                SyncLibraryBlobsToCloudUseCase(
                    LibraryCloudSyncAdapter(
                        appContext,
                        database.libraryItemDao(),
                        database.libraryItemSyncDao(),
                        EncryptedMediaFileStore(cryptoManager),
                        testSensitiveSelfHealer(localEncryption, loggingPort),
                    ),
                    FirebaseCloudStorageAdapter(storage, loggingPort),
                    cryptoManager,
                    userIdProvider,
                ),
                loggingPort,
                userIdProvider,
                syncTrigger,
                EmitOperationOutcomeUseCase(telemetryEventPort),
                SystemClock(),
            )
    }
}
