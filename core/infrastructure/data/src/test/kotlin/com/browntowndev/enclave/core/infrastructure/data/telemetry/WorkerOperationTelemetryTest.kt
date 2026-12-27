package com.browntowndev.enclave.core.infrastructure.data.telemetry

import androidx.work.ListenableWorker
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
@DisplayName("WorkerOperationTelemetry")
class WorkerOperationTelemetryTest {
    private val telemetryEventPort = FakeTelemetryEventPort()
    private val emitOperationOutcomeUseCase = EmitOperationOutcomeUseCase(telemetryEventPort)
    private val loggingPort = StubLoggingPort()

    /** LoggingPort stub with injectable secondary failures (372-2). */
    private class StubLoggingPort(
        var warningFailure: Throwable? = null,
        var recordFailure: Throwable? = null,
    ) : LoggingPort {
        val exceptionalCalls = mutableListOf<Triple<String, String, Throwable>>()

        override fun debug(
            tag: String,
            message: String,
        ) = Unit

        override fun info(
            tag: String,
            message: String,
        ) = Unit

        override fun warning(
            tag: String,
            message: String,
        ) {
            warningFailure?.let { throw it }
        }

        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) = Unit

        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
            correlationId: String?,
        ) {
            recordFailure?.let { throw it }
            exceptionalCalls += Triple(tag, message, throwable)
        }
    }

    private suspend fun emit(
        resultKind: WorkerResultKind,
        pendingFailure: WorkerFailureContext? = null,
        logger: StubLoggingPort = loggingPort,
    ) {
        WorkerOperationTelemetry.emitForResult(
            emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
            logger = logger,
            tag = "TestWorker",
            operationName = "test.operation",
            resultKind = resultKind,
            startedMs = 1_000L,
            nowMs = 1_250L,
            retryAttempt = 0,
            pendingFailure = pendingFailure,
            retryFallbackMessage = "test_retry",
            failureFallbackMessage = "test_failed",
        )
    }

    @Test
    fun `success without a recorded failure emits SUCCESS and records nothing exceptional`() =
        runTest {
            emit(WorkerResultKind.SUCCESS)

            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertEquals(null, outcome.failureClass)
            assertEquals(250L, outcome.latencyMs)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `success with a recorded failure emits EXPECTED failure`() =
        runTest {
            emit(
                WorkerResultKind.SUCCESS,
                pendingFailure = WorkerFailureContext(OperationErrorType.AUTH_NOT_ENTITLED, "subscription_required"),
            )

            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.AUTH_NOT_ENTITLED, outcome.errorType)
            assertEquals("subscription_required", outcome.errorMessage)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `retry emits EXPECTED failure and never records exceptional`() =
        runTest {
            val cause = RuntimeException("transient")
            emit(
                WorkerResultKind.RETRY,
                pendingFailure = WorkerFailureContext.forAttempt(OperationErrorType.NETWORK_TIMEOUT, 0, cause),
            )

            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals("network_timeout after 1 attempts", outcome.errorMessage)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `retry without a recorded failure uses retryFallbackMessage and emits EXPECTED failure`() =
        runTest {
            emit(WorkerResultKind.RETRY)

            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.UNKNOWN, outcome.errorType)
            assertEquals("test_retry", outcome.errorMessage)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `failure emits EXCEPTIONAL and records the real cause exactly once`() =
        runTest {
            val cause = IllegalStateException("real cause")
            emit(
                WorkerResultKind.FAILURE,
                pendingFailure = WorkerFailureContext(OperationErrorType.HTTP_5XX, "http_5xx after 1 attempts", cause),
            )

            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(true, outcome.isTerminal)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            assertEquals(cause, loggingPort.exceptionalCalls.single().third)
            assertEquals("http_5xx after 1 attempts", loggingPort.exceptionalCalls.single().second)
        }

    @Test
    fun `failure without a throwable synthesizes a bounded IllegalStateException exactly once`() =
        runTest {
            emit(
                WorkerResultKind.FAILURE,
                pendingFailure = WorkerFailureContext(OperationErrorType.VALIDATION_FAILED, "missing_chat_id"),
            )

            assertEquals(1, loggingPort.exceptionalCalls.size)
            val recorded = loggingPort.exceptionalCalls.single().third
            assertTrue(recorded is IllegalStateException)
            assertEquals("missing_chat_id", recorded.message)
        }

    @Test
    fun `failure without a recorded failure uses failureFallbackMessage and synthesizes IllegalStateException`() =
        runTest {
            emit(WorkerResultKind.FAILURE)

            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.UNKNOWN, outcome.errorType)
            assertEquals("test_failed", outcome.errorMessage)
            assertEquals(true, outcome.isTerminal)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            val recorded = loggingPort.exceptionalCalls.single().third
            assertTrue(recorded is IllegalStateException)
            assertEquals("test_failed", recorded.message)
        }

    @Test
    fun `throwing fallback warning cannot break emission`() =
        runTest {
            telemetryEventPort.emitFailure = RuntimeException("emit sink broken")
            val logger =
                StubLoggingPort(
                    warningFailure = RuntimeException("warning sink broken"),
                    recordFailure = RuntimeException("record sink broken"),
                )

            // Both the exceptional-record warning path and the
            // emit-failure warning path must swallow the secondary throw.
            emit(
                WorkerResultKind.FAILURE,
                pendingFailure = WorkerFailureContext(OperationErrorType.UNKNOWN, "test_failed"),
                logger = logger,
            )
            emit(WorkerResultKind.RETRY, logger = logger)
        }

    @Test
    fun `throwing exceptional record cannot break emission`() =
        runTest {
            val logger = StubLoggingPort(recordFailure = RuntimeException("record sink broken"))
            val cause = RuntimeException("real cause")
            emit(
                WorkerResultKind.FAILURE,
                pendingFailure = WorkerFailureContext(OperationErrorType.HTTP_5XX, "http_5xx", cause),
                logger = logger,
            )

            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
        }

    @Test
    fun `cancellation from exceptional recording still propagates`() =
        runTest {
            val logger = StubLoggingPort(recordFailure = CancellationException("cancelled"))

            assertThrows<CancellationException> {
                emit(
                    WorkerResultKind.FAILURE,
                    pendingFailure = WorkerFailureContext(OperationErrorType.UNKNOWN, "test_failed"),
                    logger = logger,
                )
            }
            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
        }

    @Test
    fun `WorkerRunResult preserves kind and WorkManager outputData`() {
        val data = workDataOf("key" to "value")

        assertEquals(WorkerResultKind.SUCCESS, WorkerRunResult.success().kind)
        assertEquals(ListenableWorker.Result.success(), WorkerRunResult.success().toWorkManagerResult())
        assertEquals(ListenableWorker.Result.success(data), WorkerRunResult.success(data).toWorkManagerResult())

        assertEquals(WorkerResultKind.RETRY, WorkerRunResult.retry().kind)
        assertEquals(ListenableWorker.Result.retry(), WorkerRunResult.retry().toWorkManagerResult())

        assertEquals(WorkerResultKind.FAILURE, WorkerRunResult.failure().kind)
        assertEquals(ListenableWorker.Result.failure(), WorkerRunResult.failure().toWorkManagerResult())
        assertEquals(ListenableWorker.Result.failure(data), WorkerRunResult.failure(data).toWorkManagerResult())
    }
}
