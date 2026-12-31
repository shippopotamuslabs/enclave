@file:Suppress("ForbiddenMockKInTests") // FirebaseStorage/StorageReference are Firebase SDK types kept as mocks; all Enclave-owned collaborators use real DAOs and :core:support:testing fakes.

package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.content.UserContentException
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.application.usecase.sync.SyncLibraryBlobsToCloudUseCase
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
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.StorageReference
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class, InMemoryEnclaveDatabaseExtension::class)
@Tag("slow")
class MediaCloudSyncWorkerTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var context: Context
    private lateinit var database: EnclaveDatabase
    private val storage = mockk<FirebaseStorage>(relaxed = true)
    private val telemetry = FakeTelemetry()
    private val cryptoManager = FakeCryptoManagerPort()
    private val userContent = FakeUserContentPort()
    private val localEncryption = FakeLocalDataEncryptionService()
    private val userIdProvider = { "user123" }
    private val localDataOwner =
        LocalDataOwner(FakeSettingsPort(initial = SettingsData(localDataOwnerUid = "user123")))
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
                FakeEntitlementPort(EntitlementState.Entitled()),
                SyncExpectedFailureEmitter(telemetry, SystemClock(), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)),
                CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                userIdProvider = userIdProvider,
            )
        database =
            currentInMemoryEnclaveDatabase()
        cryptoManager.isDeviceKeyAvailableValue = true
        worker =
            TestListenableWorkerBuilder<MediaCloudSyncWorker>(context)
                .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user123"))
                .setWorkerFactory(MediaCloudSyncWorkerFactory())
                .build()
    }

    @Test
    fun `doWork re-seals chunks when only a legacy stagingRemoteUrl is present`() =
        runBlocking {
            // Arrange: ENC-1388 — a legacy staged Storage URL no longer skips
            // the upload; the row re-seals via chunks and records a manifest.
            val mediaId = "media1"
            val stagingUrl = "https://firebasestorage.googleapis.com/v0/b/bucket/o/users%2Fuser123%2Fmedia%2Fmedia1?alt=media"
            val mediaFile =
                kotlin.io.path
                    .createTempFile(suffix = ".jpg")
                    .toFile()
            mediaFile.deleteOnExit()
            EncryptedMediaFileStore(cryptoManager).writeEncryptedOrThrow(mediaFile, byteArrayOf(1, 2, 3))
            cryptoManager.encryptBytesCalls.clear()
            val media =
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
                    stagingRemoteUrl = "PCENC:v1:aes-gcm:$stagingUrl",
                )
            database.libraryItemDao().insertItem(media)

            // Act
            val result = worker.doWork()

            // Assert
            assertEquals(ListenableWorker.Result.success(), result)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("media.cloud.sync", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            // No device-key blob encrypt and no Storage upload on the migrated path.
            assertTrue(cryptoManager.encryptBytesCalls.isEmpty())
            verify(exactly = 0) { storage.reference }
            assertEquals(listOf(Triple("library-blob-$mediaId", 0, 3)), userContent.encryptChunkCalls)
            // It was marked uploaded with a manifest and the staging URL cleared.
            val stored = database.libraryItemDao().getItemById(mediaId)
            assertTrue(stored?.remoteUrl?.contains("blobmanifest:v2") == true)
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

            // ENC-1388: the entitlement gate surfaces on chunk encrypt as a
            // typed user-content 403 (terminal, not retried).
            userContent.encryptChunkFailureAtIndex = 0
            userContent.encryptChunkFailure =
                UserContentException(
                    errorType = OperationErrorType.AUTH_NOT_ENTITLED,
                    message = "User content not entitled.",
                    httpStatus = 403,
                )

            // Act
            val result = worker.doWork()

            // Assert: terminal failure, no retry churn.
            assertEquals(ListenableWorker.Result.failure(), result)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("media.cloud.sync", outcome.operationName.value)
            assertEquals(OperationErrorType.AUTH_NOT_ENTITLED, outcome.errorType)
            assertEquals(true, outcome.isTerminal)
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

            // ENC-1388: transient transport failure on chunk encrypt.
            userContent.encryptChunkFailureAtIndex = 0
            userContent.encryptChunkFailure = RuntimeException("connection reset")

            // Act
            val result = worker.doWork()

            // Assert: transient errors keep the retry behavior.
            assertEquals(ListenableWorker.Result.retry(), result)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("media.cloud.sync", outcome.operationName.value)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(false, outcome.isTerminal)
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
    fun `doWork records terminal session_aborted outcome on owner mismatch`() =
        runBlocking {
            val mismatchOwner =
                LocalDataOwner(FakeSettingsPort(initial = SettingsData(localDataOwnerUid = "other-owner")))
            val factory =
                object : androidx.work.WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters,
                    ): ListenableWorker =
                        MediaCloudSyncWorker(
                            appContext,
                            workerParameters,
                            SyncLibraryBlobsToCloudUseCase(
                                LibraryBlobUploadSyncAdapter(
                                    appContext,
                                    database.libraryItemSyncDao(),
                                    EncryptedMediaFileStore(cryptoManager),
                                    testSensitiveSelfHealer(localEncryption),
                                ),
                                FirebaseCloudStorageAdapter(storage),
                                cryptoManager,
                                userContent,
                                mismatchOwner,
                                userIdProvider,
                            ),
                            userIdProvider,
                            syncTrigger,
                            telemetry,
                            SystemClock(),
                        )
                }
            val ownerMismatchWorker =
                TestListenableWorkerBuilder<MediaCloudSyncWorker>(context)
                    .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user123"))
                    .setWorkerFactory(factory)
                    .build()

            val result = ownerMismatchWorker.doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("media.cloud.sync", outcome.operationName.value)
            assertEquals(true, outcome.isTerminal)
            assertTrue(userContent.encryptChunkCalls.isEmpty())
        }

    @Test
    fun `doWork retries without deleting cloud media when vault is locked`() =
        runBlocking {
            cryptoManager.isDeviceKeyAvailableValue = false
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
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("media.cloud.sync", outcome.operationName.value)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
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

            // Act
            val result = worker.doWork()

            // Assert
            assertEquals(ListenableWorker.Result.success(), result)
            verify(exactly = 0) { storage.reference }
            assertEquals(listOf(Triple("library-blob-$mediaId", 0, 3)), userContent.encryptChunkCalls)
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
                    LibraryBlobUploadSyncAdapter(
                        appContext,
                        database.libraryItemSyncDao(),
                        EncryptedMediaFileStore(cryptoManager),
                        testSensitiveSelfHealer(localEncryption),
                    ),
                    FirebaseCloudStorageAdapter(storage),
                    cryptoManager,
                    userContent,
                    localDataOwner,
                    userIdProvider,
                ),
                userIdProvider,
                syncTrigger,
                telemetry,
                SystemClock(),
            )
    }
}
