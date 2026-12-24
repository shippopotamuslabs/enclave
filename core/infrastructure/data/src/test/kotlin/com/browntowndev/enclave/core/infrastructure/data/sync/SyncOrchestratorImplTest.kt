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
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class SyncOrchestratorImplTest {
    private lateinit var workManager: WorkManager
    private lateinit var loggingPort: FakeLoggingPort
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
                .setWorkerFactory(HoldingWorkerFactory())
                .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        workManager = WorkManager.getInstance(context)
        loggingPort = FakeLoggingPort()
        currentUid = "user-1"
        orchestrator = SyncOrchestratorImpl(workManager, { currentUid }, loggingPort)
    }

    @AfterEach
    fun tearDown() {
        workManager.cancelAllWork()
    }

    @Test
    fun `enqueueInitialSync logs warning and skips when user ID is blank`() =
        runTest {
            currentUid = "   "

            orchestrator.enqueueInitialSync(uploadLocalFirst = false)

            assertTrue(workManager.getWorkInfosForUniqueWork(CloudSyncTrigger.WORK_INITIAL_SYNC).get().isEmpty())
            assertEquals(1, loggingPort.warningCalls.size)
            assertTrue(loggingPort.warningCalls.single().second.contains("signed-out or blank user ID"))
        }

    @Test
    fun `enqueueInitialSync logs info when enqueuing and debug when matching active work exists`() =
        runTest {
            orchestrator.enqueueInitialSync(uploadLocalFirst = false)
            assertEquals(1, loggingPort.infoCalls.size)
            assertTrue(loggingPort.infoCalls.single().second.contains("policy=REPLACE"))

            orchestrator.enqueueInitialSync(uploadLocalFirst = false)
            assertEquals(1, loggingPort.infoCalls.size)
            assertEquals(1, loggingPort.debugCalls.size)
            assertTrue(loggingPort.debugCalls.single().second.contains("matching active work"))
        }

    private class HoldingWorkerFactory : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker = HoldingWorker(appContext, workerParameters)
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
