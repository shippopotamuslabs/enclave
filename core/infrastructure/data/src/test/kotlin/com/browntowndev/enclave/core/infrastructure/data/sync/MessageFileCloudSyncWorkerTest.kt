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
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.application.usecase.sync.SyncMessageFilesToCloudUseCase
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseExtension
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseTest
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileEntity
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.StorageReference
import io.mockk.every
import io.mockk.mockk
import java.util.Date
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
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
class MessageFileCloudSyncWorkerTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var context: Context
    private lateinit var database: EnclaveDatabase
    private val storage = mockk<FirebaseStorage>(relaxed = true)
    private val telemetry = FakeTelemetry()
    private val cryptoManager = FakeCryptoManagerPort()
    private val userContent = FakeUserContentPort()
    private val localDataOwner =
        LocalDataOwner(FakeSettingsPort(initial = SettingsData(localDataOwnerUid = "user123")))
    private val userIdProvider: () -> String? = { "user123" }
    private val localEncryption = FakeLocalDataEncryptionService()
    private lateinit var syncTrigger: CloudSyncTrigger

    private lateinit var worker: MessageFileCloudSyncWorker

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
            TestListenableWorkerBuilder<MessageFileCloudSyncWorker>(context)
                .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user123"))
                .setWorkerFactory(MessageFileCloudSyncWorkerFactory())
                .build()
    }

    @Test
    fun `doWork re-seals chunks when only a legacy stagingRemoteUrl is present`() =
        runTest {
            // Arrange
            val fileId = "file1"
            val stagingUrl = "https://firebasestorage.googleapis.com/v0/b/bucket/o/users%2Fuser123%2Ffiles%2Ffile1?alt=media"
            val file =
                MessageFileEntity(
                    id = fileId,
                    messageId = "msg1",
                    name = "test.txt",
                    mimeType = MimeType.PLAIN_TEXT,
                    content = "test content",
                    stagingRemoteUrl = "PCENC:v1:aes-gcm:$stagingUrl",
                )
            // FK parents first: message files reference message.id ("msg1"),
            // which itself references chat.id ("chat1").
            database.chatDao().insertIfAbsent(
                ChatEntity(id = ChatId("chat1"), name = "Chat", created = Date(0), lastModified = Date(0), pinned = false),
            )
            database.messageCommandDao().insertIfAbsent(
                MessageEntity(id = MessageId("msg1"), chatId = ChatId("chat1"), content = "seed", role = Role.USER),
            )
            database.messageFileDao().insert(file)

            // ENC-1388: legacy staging URL no longer skips the upload.

            // Act
            val result = worker.doWork()

            // Assert
            assertEquals(ListenableWorker.Result.success(), result)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("messagefile.cloud.sync", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            // It was marked uploaded with a chunk manifest and the staging URL cleared
            io.mockk.verify(exactly = 0) { storage.reference }
            assertEquals(listOf(Triple("message-file-$fileId", 0, "test content".toByteArray().size)), userContent.encryptChunkCalls)
            val stored = database.messageFileDao().getById(fileId)
            assertTrue(stored?.remoteUrl?.contains("blobmanifest:v2") == true)
            assertEquals("UPLOADED", stored?.syncStatus)
            assertNull(stored?.stagingRemoteUrl)
        }

    @Test
    fun `doWork returns failure when upload is not authorized`() =
        runTest {
            // Arrange: a pending upload whose chunk encrypt hits the subscription gate (ENC-1388).
            seedPendingFile("file-denied", "msg-denied")
            userContent.encryptChunkFailureAtIndex = 0
            userContent.encryptChunkFailure = storageNotAuthorized()

            // Act
            val result = worker.doWork()

            // Assert: terminal failure, no retry churn.
            assertEquals(ListenableWorker.Result.failure(), result)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("messagefile.cloud.sync", outcome.operationName.value)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
            assertEquals(true, outcome.isTerminal)
        }

    @Test
    fun `doWork returns retry when upload fails transiently`() =
        runTest {
            // Arrange: a pending upload whose chunk encrypt fails transiently (ENC-1388).
            seedPendingFile("file-transient", "msg-transient")
            userContent.encryptChunkFailureAtIndex = 0
            userContent.encryptChunkFailure = RuntimeException("connection reset")

            // Act
            val result = worker.doWork()

            // Assert: transient errors keep the retry behavior.
            assertEquals(ListenableWorker.Result.retry(), result)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("messagefile.cloud.sync", outcome.operationName.value)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(false, outcome.isTerminal)
        }

    @Test
    fun `doWork returns failure when origin UID mismatches current user`() =
        runTest {
            seedPendingFile("file-mismatch", "msg-mismatch")
            val mismatchedWorker =
                TestListenableWorkerBuilder<MessageFileCloudSyncWorker>(context)
                    .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "other-user"))
                    .setWorkerFactory(MessageFileCloudSyncWorkerFactory())
                    .build()

            val result = mismatchedWorker.doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            io.mockk.verify(exactly = 0) { storage.reference }
        }

    @Test
    fun `doWork retries without deleting cloud files when vault is locked`() =
        runTest {
            cryptoManager.isDeviceKeyAvailableValue = false
            database.chatDao().insertIfAbsent(
                ChatEntity(id = ChatId("chat-del"), name = "Chat", created = Date(0), lastModified = Date(0), pinned = false),
            )
            database.messageCommandDao().insertIfAbsent(
                MessageEntity(id = MessageId("msg-del"), chatId = ChatId("chat-del"), content = "seed", role = Role.USER),
            )
            database.messageFileDao().insert(
                MessageFileEntity(
                    id = "file-del",
                    messageId = "msg-del",
                    name = "test.txt",
                    mimeType = MimeType.PLAIN_TEXT,
                    content = "test content",
                    deleted = true,
                    pendingSync = 1,
                ),
            )

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            io.mockk.verify(exactly = 0) { storage.reference }
        }

    private suspend fun seedPendingFile(
        fileId: String,
        messageId: String,
    ) {
        database.chatDao().insertIfAbsent(
            ChatEntity(id = ChatId("chat1"), name = "Chat", created = Date(0), lastModified = Date(0), pinned = false),
        )
        database.messageCommandDao().insertIfAbsent(
            MessageEntity(id = MessageId(messageId), chatId = ChatId("chat1"), content = "seed", role = Role.USER),
        )
        database.messageFileDao().insert(
            MessageFileEntity(
                id = fileId,
                messageId = messageId,
                name = "test.txt",
                mimeType = MimeType.PLAIN_TEXT,
                content = "test content",
            ),
        )
    }

    private fun storageNotAuthorized(): StorageException {
        val exception = mockk<StorageException>()
        every { exception.errorCode } returns StorageException.ERROR_NOT_AUTHORIZED
        every { exception.cause } returns null
        return exception
    }

    private inner class MessageFileCloudSyncWorkerFactory : androidx.work.WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker =
            MessageFileCloudSyncWorker(
                appContext,
                workerParameters,
                SyncMessageFilesToCloudUseCase(
                    MessageFileCloudSyncAdapter(database.messageFileDao(), localEncryption),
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
