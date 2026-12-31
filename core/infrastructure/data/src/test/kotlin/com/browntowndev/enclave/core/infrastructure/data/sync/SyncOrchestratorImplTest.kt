package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.impl.utils.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class SyncOrchestratorImplTest {
    private lateinit var workManager: WorkManager
    private lateinit var telemetry: FakeTelemetry
    private val workerFactory = SyncTestWorkerFactory()
    private var currentUid: String? = "user-1"
    private lateinit var orchestrator: SyncOrchestratorImpl

    @BeforeEach
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val config =
            Configuration
                .Builder()
                .setTaskExecutor(SynchronousExecutor())
                .setExecutor(SynchronousExecutor())
                .setWorkerFactory(workerFactory)
                .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        workManager = WorkManager.getInstance(context)
        telemetry = FakeTelemetry()
        currentUid = "user-1"
        val emitter =
            SyncExpectedFailureEmitter(telemetry, SystemClock(), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined))
        orchestrator =
            SyncOrchestratorImpl(
                workManager,
                { currentUid },
                emitter,
                CloudSyncTrigger(
                    workManager,
                    FakeEntitlementPort(),
                    emitter,
                    CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                ),
            )
    }

    @AfterEach
    fun tearDown() {
        workManager.cancelAllWork()
    }

    @Test
    fun `enqueueInitialSync logs warning and skips when user ID is blank`() =
        runTest {
            withRecordingDebugLog { logging ->
                currentUid = "   "

                orchestrator.enqueueInitialSync(uploadLocalFirst = false)

                assertTrue(workManager.getWorkInfosForUniqueWork(CloudSyncTrigger.WORK_INITIAL_SYNC).get().isEmpty())
                assertEquals(1, logging.warningCalls.size)
                assertTrue(logging.warningCalls.single().second.contains("signed-out or blank user ID"))
                val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
                assertEquals(OPERATION_SYNC_ENQUEUE, outcome.operationName.value)
                assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
                assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
                assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
            }
        }

    @Test
    fun `enqueueInitialSync logs info when enqueuing and debug when matching active work exists`() =
        runTest {
            withRecordingDebugLog { logging ->
                orchestrator.enqueueInitialSync(uploadLocalFirst = false)
                assertEquals(1, logging.infoCalls.size)
                assertTrue(logging.infoCalls.single().second.contains("policy=REPLACE"))

                orchestrator.enqueueInitialSync(uploadLocalFirst = false)
                assertEquals(1, logging.infoCalls.size)
                assertEquals(1, logging.debugCalls.size)
                assertTrue(logging.debugCalls.single().second.contains("matching active work"))
                assertTrue(telemetry.emittedEvents.filterIsInstance<OperationOutcome>().isEmpty())
            }
        }

    @Test
    fun `awaitInitialSync signed-out emits one expected outcome and fails`() =
        runTest {
            currentUid = null

            val result = orchestrator.awaitInitialSync(uploadLocalFirst = true)

            assertTrue(result.isFailure)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals(OPERATION_SYNC_ENQUEUE, outcome.operationName.value)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
        }

    @Test
    fun `awaitInitialSync work failure emits initial-result outcome distinct from worker operation`() =
        runTest {
            workerFactory.failWorker = true

            val result = orchestrator.awaitInitialSync(uploadLocalFirst = false)

            assertTrue(result.isFailure)
            assertEquals("boom", result.exceptionOrNull()?.message)
            val outcomes = telemetry.emittedEvents.filterIsInstance<OperationOutcome>()
            assertEquals(1, outcomes.size)
            assertEquals(SyncOrchestratorImpl.OPERATION_INITIAL_RESULT, outcomes.single().operationName.value)
            assertEquals(OperationErrorType.TRANSIENT_RETRY, outcomes.single().errorType)
            assertEquals(FailureClassification.EXPECTED, outcomes.single().effectiveFailureClass)
        }

    @Test
    fun `signed-out enqueue cancellation during emit propagates and records nothing`() =
        runTest {
            currentUid = null
            telemetry.emitFailure = CancellationException("cancelled")

            val thrown =
                runCatching { orchestrator.enqueueInitialSync(uploadLocalFirst = false) }.exceptionOrNull()

            assertTrue(thrown is CancellationException)
            assertTrue(telemetry.emittedEvents.filterIsInstance<OperationOutcome>().isEmpty())
        }

    @Test
    fun `enqueue then await with same uid and upload flag executes worker exactly once`() =
        runTest {
            workerFactory.gatedWorker = true

            orchestrator.enqueueInitialSync(uploadLocalFirst = true)
            assertEquals(1, workerFactory.executionCount)
            val enqueuedId =
                workManager.getWorkInfosForUniqueWork(CloudSyncTrigger.WORK_INITIAL_SYNC).get().single().id

            val awaited = async { orchestrator.awaitInitialSync(uploadLocalFirst = true) }
            advanceUntilIdle()

            assertEquals(1, workerFactory.executionCount)
            val infos = workManager.getWorkInfosForUniqueWork(CloudSyncTrigger.WORK_INITIAL_SYNC).get()
            assertEquals(1, infos.size)
            assertEquals(enqueuedId, infos.single().id)

            workerFactory.gatedFutures.single().set(ListenableWorker.Result.success())
            assertTrue(awaited.await().isSuccess)
            assertEquals(1, workerFactory.executionCount)
        }

    @Test
    fun `two concurrent awaits reuse one work execution`() =
        runTest {
            workerFactory.gatedWorker = true

            val first = async { orchestrator.awaitInitialSync(uploadLocalFirst = false) }
            val second = async { orchestrator.awaitInitialSync(uploadLocalFirst = false) }
            advanceUntilIdle()

            assertEquals(1, workerFactory.executionCount)
            assertEquals(1, workManager.getWorkInfosForUniqueWork(CloudSyncTrigger.WORK_INITIAL_SYNC).get().size)

            workerFactory.gatedFutures.single().set(ListenableWorker.Result.success())
            assertTrue(first.await().isSuccess)
            assertTrue(second.await().isSuccess)
            assertEquals(1, workerFactory.executionCount)
        }

    // ENC-1347 race regression: both callers run on real Default-pool threads, so the
    // find-or-enqueue sequence genuinely races (the WorkManager SynchronousExecutor only
    // serializes the worker start, not the two callers). The Impl mutex must serialize
    // find-or-enqueue so the second caller reuses the first caller's work.
    @Test
    fun `two concurrent awaits on real threads execute worker once and both succeed`() =
        runBlocking {
            workerFactory.gatedWorker = true

            val first = async(Dispatchers.Default) { orchestrator.awaitInitialSync(uploadLocalFirst = true) }
            val second = async(Dispatchers.Default) { orchestrator.awaitInitialSync(uploadLocalFirst = true) }

            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (workerFactory.gatedFutures.isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(10)
            }
            // Give the second caller time to finish its find-or-enqueue under the mutex.
            Thread.sleep(200)

            assertEquals(1, workerFactory.executionCount)
            assertEquals(1, workManager.getWorkInfosForUniqueWork(CloudSyncTrigger.WORK_INITIAL_SYNC).get().size)
            assertEquals(1, workerFactory.gatedFutures.size)

            workerFactory.gatedFutures.single().set(ListenableWorker.Result.success())
            assertTrue(withTimeout(10_000) { first.await() }.isSuccess)
            assertTrue(withTimeout(10_000) { second.await() }.isSuccess)
            assertEquals(1, workerFactory.executionCount)
        }

    @Test
    fun `await after finished work enqueues fresh work`() =
        runTest {
            workerFactory.gatedWorker = true

            val first = async { orchestrator.awaitInitialSync(uploadLocalFirst = true) }
            advanceUntilIdle()
            assertEquals(1, workerFactory.executionCount)
            workerFactory.gatedFutures[0].set(ListenableWorker.Result.success())
            assertTrue(first.await().isSuccess)

            val second = async { orchestrator.awaitInitialSync(uploadLocalFirst = true) }
            advanceUntilIdle()

            assertEquals(2, workerFactory.executionCount)
            assertEquals(2, workerFactory.gatedFutures.size)
            workerFactory.gatedFutures[1].set(ListenableWorker.Result.success())
            assertTrue(second.await().isSuccess)
            assertEquals(2, workerFactory.executionCount)
        }

    private class SyncTestWorkerFactory : WorkerFactory() {
        var failWorker = false
        var gatedWorker = false
        var executionCount = 0
        val gatedFutures = mutableListOf<SettableFuture<ListenableWorker.Result>>()

        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker =
            when {
                failWorker -> FailingWorker(appContext, workerParameters)
                gatedWorker -> GatedWorker(appContext, workerParameters, this)
                else -> HoldingWorker(appContext, workerParameters)
            }
    }

    private class GatedWorker(
        context: Context,
        params: WorkerParameters,
        private val factory: SyncTestWorkerFactory,
    ) : ListenableWorker(context, params) {
        override fun startWork(): ListenableFuture<Result> {
            factory.executionCount++
            val future = SettableFuture.create<Result>()
            factory.gatedFutures += future
            return future
        }
    }

    private class FailingWorker(
        context: Context,
        params: WorkerParameters,
    ) : ListenableWorker(context, params) {
        override fun startWork(): ListenableFuture<Result> =
            Futures.immediateFuture(
                Result.failure(workDataOf(InitialSyncWorker.KEY_PROGRESS_STATUS to "boom")),
            )
    }

    private class HoldingWorker(
        context: Context,
        params: WorkerParameters,
    ) : ListenableWorker(context, params) {
        override fun startWork(): ListenableFuture<Result> = PendingFuture()
    }

    private class PendingFuture<T> : ListenableFuture<T> {
        private var cancelled = false

        override fun cancel(mayInterruptIfRunning: Boolean): Boolean {
            cancelled = true
            return true
        }

        override fun isCancelled(): Boolean = cancelled

        override fun isDone(): Boolean = cancelled

        override fun get(): T = throw UnsupportedOperationException("PendingFuture never completes")

        override fun get(
            timeout: Long,
            unit: TimeUnit,
        ): T = throw UnsupportedOperationException("PendingFuture never completes")

        override fun addListener(
            listener: Runnable,
            executor: Executor,
        ) = Unit
    }
}
