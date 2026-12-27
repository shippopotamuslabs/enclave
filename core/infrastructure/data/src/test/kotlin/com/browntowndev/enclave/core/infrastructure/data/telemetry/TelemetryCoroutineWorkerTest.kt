package com.browntowndev.enclave.core.infrastructure.data.telemetry

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
@DisplayName("TelemetryCoroutineWorker")
class TelemetryCoroutineWorkerTest {
    private lateinit var context: Context
    private val telemetryEventPort = FakeTelemetryEventPort()
    private val loggingPort = FakeLoggingPort()

    private class SteppingClock(
        private var currentMs: Long = 1_000L,
        private val stepMs: Long = 250L,
    ) : Clock {
        override fun currentTimeMillis(): Long {
            val value = currentMs
            currentMs += stepMs
            return value
        }
    }

    private class TestTelemetryWorker(
        context: Context,
        params: WorkerParameters,
        emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        loggingPort: LoggingPort,
        clock: Clock,
        private val block: suspend (WorkerFailureRecorder) -> WorkerRunResult,
    ) : TelemetryCoroutineWorker(context, params, emitOperationOutcomeUseCase, loggingPort, clock) {
        override val telemetryOperationName: String = "test.worker"
        override val telemetryTag: String = "TestTelemetryWorker"
        override val telemetryRetryFallbackMessage: String = "test_worker_retry"
        override val telemetryFailureFallbackMessage: String = "test_worker_failed"

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult = block(recorder)
    }

    private inner class Factory(
        private val clock: Clock,
        private val block: suspend (WorkerFailureRecorder) -> WorkerRunResult,
    ) : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker =
            TestTelemetryWorker(
                context = appContext,
                params = workerParameters,
                emitOperationOutcomeUseCase = EmitOperationOutcomeUseCase(telemetryEventPort),
                loggingPort = loggingPort,
                clock = clock,
                block = block,
            )
    }

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun buildWorker(
        clock: Clock = SteppingClock(),
        block: suspend (WorkerFailureRecorder) -> WorkerRunResult,
    ): TestTelemetryWorker =
        TestListenableWorkerBuilder<TestTelemetryWorker>(context)
            .setWorkerFactory(Factory(clock, block))
            .build()

    @Test
    fun `success with output data returns WorkManager success and emits SUCCESS outcome`() =
        runTest {
            val data = workDataOf("item" to "done")
            val worker = buildWorker { WorkerRunResult.success(data) }

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(data), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("test.worker", outcome.operationName)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertEquals(null, outcome.failureClass)
            assertEquals(250L, outcome.latencyMs)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `success with recorded failure keeps WorkManager success and emits EXPECTED failure`() =
        runTest {
            val worker =
                buildWorker { recorder ->
                    recorder.recordFailure(OperationErrorType.AUTH_NOT_ENTITLED, "subscription_required")
                    WorkerRunResult.success()
                }

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.AUTH_NOT_ENTITLED, outcome.errorType)
            assertEquals("subscription_required", outcome.errorMessage)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `retry returns WorkManager retry and emits EXPECTED failure`() =
        runTest {
            val worker =
                buildWorker { recorder ->
                    recorder.recordFailure(OperationErrorType.NETWORK_TIMEOUT, "timeout", RuntimeException("transient"))
                    WorkerRunResult.retry()
                }

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.NETWORK_TIMEOUT, outcome.errorType)
            assertEquals("timeout", outcome.errorMessage)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `failure with output data returns WorkManager failure and records cause once`() =
        runTest {
            val data = workDataOf("error" to "terminal")
            val cause = IllegalStateException("boom")
            val worker =
                buildWorker { recorder ->
                    recorder.recordFailure(OperationErrorType.HTTP_5XX, "http_5xx", cause)
                    WorkerRunResult.failure(data)
                }

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.failure(data), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)
            assertEquals("http_5xx", outcome.errorMessage)
            assertEquals(true, outcome.isTerminal)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            assertEquals(cause, loggingPort.exceptionalCalls.single().throwable)
        }

    @Test
    fun `cancellation propagates without emitting outcome or exceptional failure`() =
        runTest {
            val worker = buildWorker { throw CancellationException("cancelled") }

            assertThrows<CancellationException> {
                worker.doWork()
            }
            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }
}
