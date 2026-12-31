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
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
    fun `startInitialSync signed-out emits one expected outcome and fails`() =
        runTest {
            currentUid = null

            val result = orchestrator.startInitialSync(uploadLocalFirst = true)

            assertTrue(result.isFailure)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals(OPERATION_SYNC_ENQUEUE, outcome.operationName.value)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
        }

    @Test
    fun `startInitialSync work failure emits initial-result outcome distinct from worker operation`() =
        runTest {
            workerFactory.failWorker = true

            val result = orchestrator.startInitialSync(uploadLocalFirst = false)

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

    private class SyncTestWorkerFactory : WorkerFactory() {
        var failWorker = false

        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker =
            if (failWorker) FailingWorker(appContext, workerParameters) else HoldingWorker(appContext, workerParameters)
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
