package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.inference.RegenerateEmbeddingsUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseExtension
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseTest
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDaoPersist
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File
import java.util.concurrent.Executor

@ExtendWith(RobolectricExtension::class, InMemoryEnclaveDatabaseExtension::class)
@Tag("slow")
class EmbeddingRegenerationWorkerTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var context: Context
    private lateinit var workManager: WorkManager
    private lateinit var database: EnclaveDatabase

    private val coordinatorScope = TestScope()
    private lateinit var coordinator: EmbeddingRegenerationCoordinator
    private val cryptoManager = FakeCryptoManagerPort().apply { hasCachedKeyValue = true }

    private val embeddingEngine = FakeEmbeddingEngine()
    private val messageRepository = FakeMessagePort()
    private val memoriesRepository = FakeMemoriesPort()
    private val libraryItemDao = FakeLibraryItemDao()
    private val artifactBlockEmbeddingDao = FakeArtifactBlockEmbeddingDao()
    private val embeddingDao = FakeEmbeddingDao()
    private val loggingPort = FakeLoggingPort()
    private val telemetryEventPort = FakeTelemetryEventPort()

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        // Holding background executor: coordinator-scheduled work stays ENQUEUED.
        val config =
            Configuration
                .Builder()
                .setTaskExecutor(
                    androidx.work.impl.utils
                        .SynchronousExecutor(),
                ).setExecutor(Executor { })
                .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        workManager = WorkManager.getInstance(context)
        database =
            currentInMemoryEnclaveDatabase()
        coordinator = EmbeddingRegenerationCoordinator(workManager, coordinatorScope, InMemoryPreferencesDataStore())
        cryptoManager.hasCachedKeyValue = true
        embeddingEngine.uniformEmbedding = floatArrayOf(1.0f, 2.0f)

        messageRepository.seed(
            listOf(
                Message(MessageId("msg1"), ChatId("chat1"), Content("test content")),
                Message(MessageId("msg2"), ChatId("chat1"), Content("test content")),
            ),
        )
        memoriesRepository.seed(
            listOf(Memory(id = "mem1", category = MemoryCategory.FACTS, content = "memory content", createdAt = 0L, updatedAt = 0L)),
        )
    }

    @AfterEach
    fun tearDown() {
        workManager.cancelAllWork().result.get()
    }

    private fun messageDao(): MessageDao =
        MessageDao(
            database.messageQueryDao(),
            database.messageCommandDao(),
            database.messageSyncCommandDao(),
            MessageDaoPersist(database, database.messageCommandDao(), database.messageSyncCommandDao()),
        )

    /** Runs the coordinator scope until the enqueues (and debounce) settle in-memory. */
    private fun settleCoordinator() = coordinatorScope.testScheduler.advanceUntilIdle()

    @Test
    fun `worker drains coordinator queue`() =
        runTest {
            coordinator.enqueueMessage("msg1")
            coordinator.enqueueMemory("mem1")
            settleCoordinator()

            val worker = createWorker()
            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("embedding.regeneration", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            // The worker consumed the queue: nothing remains pending afterwards.
            assertTrue(coordinator.consumePending().isEmpty())
        }

    @Test
    fun `worker handles empty queue gracefully`() =
        runTest {
            val worker = createWorker()
            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
        }

    @Test
    fun `batches multiple changes into a single engine session`() =
        runTest {
            coordinator.enqueueMessage("msg1")
            coordinator.enqueueMessage("msg2")
            coordinator.enqueueMemory("mem1")
            settleCoordinator()

            val worker = createWorker()
            worker.doWork()

            // It processed everything in the one session: metadata exists for all three ids.
            assertEquals(setOf("msg1", "msg2", "mem1"), embeddingDao.metadata.keys)
        }

    @Test
    fun `engine failure triggers retry and re-enqueues items`() =
        runTest {
            embeddingEngine.failure = RuntimeException("Engine error")
            coordinator.enqueueMessage("msg1")
            settleCoordinator()

            val worker = createWorker()
            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("embedding.regeneration", outcome.operationName.value)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            // markFailed put the failed items back into the coordinator's pending queue.
            assertTrue(coordinator.consumePending().messageIds.contains("msg1"))
        }

    @Test
    fun `cancellation propagates and emits no outcome or exceptional record`() =
        runTest {
            embeddingEngine.failure = kotlinx.coroutines.CancellationException("cancelled")
            coordinator.enqueueMessage("msg1")
            settleCoordinator()

            var thrown: kotlinx.coroutines.CancellationException? = null
            try {
                createWorker().doWork()
            } catch (e: kotlinx.coroutines.CancellationException) {
                thrown = e
            }

            assertTrue(thrown != null)
            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `defers indexing cleanly without clearing durable flag when vault is locked or embedding model not ready`() =
        runTest {
            val prefsFile = File(context.filesDir, "worker_defer_test_${System.nanoTime()}.preferences_pb")
            val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { prefsFile }
            val durableCoordinator = EmbeddingRegenerationCoordinator(workManager, this, dataStore)

            durableCoordinator.enqueueMessage("msg1")
            testScheduler.advanceTimeBy(501)

            cryptoManager.hasCachedKeyValue = false
            val lockedWorker = createWorker(coordinatorOverride = durableCoordinator, params = realWorkerParameters())
            assertEquals(ListenableWorker.Result.success(), lockedWorker.doWork())

            cryptoManager.hasCachedKeyValue = true
            embeddingEngine.failure = EmbeddingModelNotReadyException("ONNX model not installed")
            val unreadyWorker = createWorker(coordinatorOverride = durableCoordinator, params = realWorkerParameters())
            assertEquals(ListenableWorker.Result.success(), unreadyWorker.doWork())

            // Durable flag remained true across both deferrals, so a fresh coordinator consumes fullScanPending.
            val reloadedCoordinator = EmbeddingRegenerationCoordinator(workManager, this, dataStore)
            assertTrue(reloadedCoordinator.consumePending().fullScanPending)
            prefsFile.delete()
        }

    @Test
    fun `promotes worker to foreground while indexing and fails terminally when retry limit reached`() =
        runTest {
            coordinator.enqueueMessage("msg1")
            settleCoordinator()

            val foregroundUpdater = RecordingForegroundUpdater()
            val worker = createWorker(params = realWorkerParameters(foregroundUpdater = foregroundUpdater))
            assertEquals(ListenableWorker.Result.success(), worker.doWork())
            assertTrue(foregroundUpdater.updates.isNotEmpty())

            embeddingEngine.failure = RuntimeException("Permanent embedding error")
            coordinator.enqueueMessage("msg2")
            settleCoordinator()

            val failingWorker = createWorker(params = realWorkerParameters(runAttemptCount = 3))
            val failResult = failingWorker.doWork()
            assertEquals(
                ListenableWorker.Result.failure(workDataOf(EmbeddingRegenerationWorker.KEY_ERROR to "Permanent embedding error")),
                failResult,
            )
            // Must not requeue after terminal failure.
            assertTrue(coordinator.consumePending().isEmpty())
        }

    private fun createWorker(
        coordinatorOverride: EmbeddingRegenerationCoordinator = coordinator,
        params: WorkerParameters? = null,
    ): EmbeddingRegenerationWorker =
        if (params != null) {
            EmbeddingRegenerationWorker(
                context,
                params,
                coordinatorOverride,
                RegenerateEmbeddingsUseCase(
                    EmbeddingRegenerationStoreAdapter(
                        messageDao(),
                        database.memoriesDao(),
                        libraryItemDao,
                        artifactBlockEmbeddingDao,
                        embeddingDao,
                        messageRepository,
                        SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService(), loggingPort),
                    ),
                    messageRepository,
                    memoriesRepository,
                    embeddingEngine,
                ),
                cryptoManager,
                loggingPort,
                EmitOperationOutcomeUseCase(telemetryEventPort),
                SystemClock(),
            )
        } else {
            TestListenableWorkerBuilder<EmbeddingRegenerationWorker>(context)
                .setWorkerFactory(EmbeddingRegenerationWorkerFactory(coordinatorOverride))
                .build()
        }

    private inner class EmbeddingRegenerationWorkerFactory(
        private val coordinatorOverride: EmbeddingRegenerationCoordinator = coordinator,
    ) : androidx.work.WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker =
            EmbeddingRegenerationWorker(
                appContext,
                workerParameters,
                coordinatorOverride,
                RegenerateEmbeddingsUseCase(
                    EmbeddingRegenerationStoreAdapter(
                        messageDao(),
                        database.memoriesDao(),
                        libraryItemDao,
                        artifactBlockEmbeddingDao,
                        embeddingDao,
                        messageRepository,
                        SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService(), loggingPort),
                    ),
                    messageRepository,
                    memoriesRepository,
                    embeddingEngine,
                ),
                cryptoManager,
                loggingPort,
                EmitOperationOutcomeUseCase(telemetryEventPort),
                SystemClock(),
            )
    }
}
