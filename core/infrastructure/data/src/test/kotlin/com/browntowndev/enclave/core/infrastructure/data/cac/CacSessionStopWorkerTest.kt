package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacPendingStopOutcome
import com.browntowndev.enclave.domain.model.cac.CacReattachOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
@DisplayName("CacSessionStopWorker")
class CacSessionStopWorkerTest {
    private lateinit var context: Context
    private lateinit var lifecycle: ScriptedLifecyclePort
    private val loggingPort = FakeLoggingPort()
    private val telemetryEventPort = FakeTelemetryEventPort()

    private class ScriptedLifecyclePort : CacSessionLifecyclePort {
        var nextOutcome: CacPendingStopOutcome = CacPendingStopOutcome.Cleared
        var processFailure: Throwable? = null
        var processPendingStopCalls: Int = 0
            private set

        override suspend fun createAndBind(
            chatId: String,
            environment: String?,
            project: String?,
        ): CacChatBinding = throw CacRemoteException.NotConfigured

        override suspend fun reattach(chatId: String): CacReattachOutcome = CacReattachOutcome.NoBinding

        override suspend fun completeAndStop(
            chatId: String,
            summary: String?,
        ) = Unit

        override suspend fun failAndStop(
            chatId: String,
            error: String?,
        ) = Unit

        override suspend fun stop(chatId: String) = Unit

        override suspend fun onChatDeleted(chatId: String) = Unit

        override suspend fun stopAllBoundSessions() = Unit

        override suspend fun processPendingStop(chatId: String): CacPendingStopOutcome {
            processPendingStopCalls++
            processFailure?.let { throw it }
            return nextOutcome
        }

        override fun observeBinding(chatId: String): Flow<CacChatBinding?> = flowOf(null)

        override suspend fun refreshBindingFromDaemonState(
            chatId: String,
            state: CacSessionState,
        ): CacChatBinding? = null

        override suspend fun recordBindingStatusIfWritable(
            chatId: String,
            status: CacSessionStatus,
        ): CacChatBinding? = null
    }

    private inner class LifecycleWorkerFactory(
        private val lifecycle: CacSessionLifecyclePort,
    ) : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker = CacSessionStopWorker(appContext, workerParameters, lifecycle, loggingPort, EmitOperationOutcomeUseCase(telemetryEventPort), SystemClock())
    }

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        lifecycle = ScriptedLifecyclePort()
    }

    private fun buildWorker(chatId: String?): CacSessionStopWorker {
        val input = if (chatId == null) workDataOf() else workDataOf(CacSessionStopWorker.KEY_CHAT_ID to chatId)
        return TestListenableWorkerBuilder<CacSessionStopWorker>(context)
            .setInputData(input)
            .setWorkerFactory(LifecycleWorkerFactory(lifecycle))
            .build()
    }

    @Test
    fun `doWork succeeds when the binding clears`() =
        runTest {
            lifecycle.nextOutcome = CacPendingStopOutcome.Cleared

            val result = buildWorker("chat-1").doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cac.session.stop", outcome.operationName)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            assertEquals(1, lifecycle.processPendingStopCalls)
        }

    @Test
    fun `doWork retries while the daemon is unreachable`() =
        runTest {
            lifecycle.nextOutcome = CacPendingStopOutcome.Retry

            val result = buildWorker("chat-1").doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cac.session.stop", outcome.operationName)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.NETWORK_OFFLINE, outcome.errorType)
            assertEquals("stop_retry", outcome.errorMessage)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            assertEquals(1, lifecycle.processPendingStopCalls)
        }

    @Test
    fun `doWork fails on daemon mismatch`() =
        runTest {
            lifecycle.nextOutcome = CacPendingStopOutcome.Mismatch

            val result = buildWorker("chat-1").doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cac.session.stop", outcome.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
            assertEquals("daemon_mismatch", outcome.errorMessage)
            assertEquals(true, outcome.isTerminal)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            assertEquals(1, lifecycle.processPendingStopCalls)
        }

    @Test
    fun `doWork retries and emits one outcome when processPendingStop throws`() =
        runTest {
            lifecycle.processFailure = java.net.SocketTimeoutException("read timed out")

            val result = buildWorker("chat-1").doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cac.session.stop", outcome.operationName)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.NETWORK_TIMEOUT, outcome.errorType)
            assertEquals("network_timeout after 2 attempts", outcome.errorMessage)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            assertEquals(1, lifecycle.processPendingStopCalls)
        }

    @Test
    fun `doWork propagates cancellation from processPendingStop with no outcome`() =
        runTest {
            lifecycle.processFailure = kotlinx.coroutines.CancellationException("cancelled")

            var thrown: kotlinx.coroutines.CancellationException? = null
            try {
                buildWorker("chat-1").doWork()
            } catch (e: kotlinx.coroutines.CancellationException) {
                thrown = e
            }

            assertTrue(thrown != null)
            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `doWork without a chat id fails without touching the lifecycle`() =
        runTest {
            val result = buildWorker(null).doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cac.session.stop", outcome.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
            assertEquals("missing_chat_id", outcome.errorMessage)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            assertEquals(0, lifecycle.processPendingStopCalls)
        }
}
