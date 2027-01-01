package com.browntowndev.enclave.core.infrastructure.data.telemetry

import androidx.work.ListenableWorker
import androidx.work.workDataOf
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.support.debuglog.DebugLogSink
import com.browntowndev.enclave.core.support.debuglog.DebugLogTestApi
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
@DisplayName("WorkerOperationTelemetry")
@OptIn(DebugLogTestApi::class)
class WorkerOperationTelemetryTest {
    private val telemetry = FakeTelemetry()

    /** DebugLog sink with injectable secondary logging failures. */
    private class ThrowingSink(
        var warningFailure: Throwable? = null,
        var errorFailure: Throwable? = null,
    ) : DebugLogSink {
        val errorCalls = mutableListOf<Triple<String, String, Throwable?>>()
        val warningMessages = mutableListOf<String>()

        override fun d(
            tag: String,
            message: String,
        ) = Unit

        override fun i(
            tag: String,
            message: String,
        ) = Unit

        override fun w(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            warningFailure?.let { throw it }
            warningMessages += message
        }

        override fun e(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            errorFailure?.let { throw it }
            errorCalls += Triple(tag, message, throwable)
        }
    }

    private suspend fun <T> withSink(
        sink: DebugLogSink,
        block: suspend () -> T,
    ): T {
        val previous = DebugLog.setSinkForTesting(sink)
        return try {
            block()
        } finally {
            DebugLog.setSinkForTesting(previous)
        }
    }

    private suspend fun emit(
        resultKind: WorkerResultKind,
        pendingFailure: WorkerFailureContext? = null,
    ) {
        WorkerOperationTelemetry.emitForResult(
            telemetry = telemetry,
            context =
                WorkerOperationContext(
                    tag = "TestWorker",
                    operationName = "test.operation",
                    retryFallbackMessage = "test_retry",
                    failureFallbackMessage = "test_failed",
                ),
            resultKind = resultKind,
            timing =
                WorkerRunTiming(
                    startedMs = 1_000L,
                    nowMs = 1_250L,
                    retryAttempt = 0,
                    pendingFailure = pendingFailure,
                ),
        )
    }

    @Test
    fun `success without a recorded failure emits SUCCESS`() =
        runTest {
            emit(WorkerResultKind.SUCCESS)

            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertEquals(null, outcome.effectiveFailureClass)
            assertEquals(250L, outcome.latencyMs)
        }

    @Test
    fun `success with a recorded failure emits EXPECTED failure`() =
        runTest {
            emit(
                WorkerResultKind.SUCCESS,
                pendingFailure = WorkerFailureContext(OperationErrorType.AUTH_NOT_ENTITLED, "subscription_required"),
            )

            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.AUTH_NOT_ENTITLED, outcome.errorType)
            assertEquals(false, outcome.isTerminal)
        }

    @Test
    fun `retry emits EXPECTED failure`() =
        runTest {
            val cause = RuntimeException("transient")
            emit(
                WorkerResultKind.RETRY,
                pendingFailure = WorkerFailureContext.forAttempt(OperationErrorType.NETWORK_TIMEOUT, 0, cause),
            )

            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.NETWORK_TIMEOUT, outcome.errorType)
        }

    @Test
    fun `retry without a recorded failure uses TRANSIENT_RETRY`() =
        runTest {
            emit(WorkerResultKind.RETRY)

            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.TRANSIENT_RETRY, outcome.errorType)
            assertEquals(false, outcome.isTerminal)
        }

    @Test
    fun `failure emits EXCEPTIONAL terminal OperationOutcome and logs locally`() =
        runTest {
            withRecordingDebugLog { logging ->
                val cause = IllegalStateException("real cause")
                emit(
                    WorkerResultKind.FAILURE,
                    pendingFailure = WorkerFailureContext(OperationErrorType.HTTP_5XX, "http_5xx after 1 attempts", cause),
                )

                val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
                assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
                assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
                assertEquals(true, outcome.isTerminal)
                assertEquals(1, logging.errorWithThrowableCalls.size)
                val call = logging.errorWithThrowableCalls.single()
                assertEquals("TestWorker", call.tag)
                assertEquals("http_5xx after 1 attempts", call.message)
                assertTrue(call.throwable.message.orEmpty().contains("real cause"))
            }
        }

    @Test
    fun `throwing terminal error log degrades to warning and still emits outcome`() =
        runTest {
            val sink = ThrowingSink(errorFailure = RuntimeException("log sink broken"))
            withSink(sink) {
                emit(
                    WorkerResultKind.FAILURE,
                    pendingFailure = WorkerFailureContext(OperationErrorType.HTTP_5XX, "http_5xx"),
                )
            }

            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
            assertEquals(listOf("Failed to log terminal failure: RuntimeException"), sink.warningMessages)
        }

    @Test
    fun `failure without a throwable emits EXCEPTIONAL terminal OperationOutcome`() =
        runTest {
            emit(
                WorkerResultKind.FAILURE,
                pendingFailure = WorkerFailureContext(OperationErrorType.VALIDATION_FAILED, "missing_chat_id"),
            )

            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
            assertEquals(true, outcome.isTerminal)
        }

    @Test
    fun `failure without a recorded failure uses UNKNOWN fail-closed`() =
        runTest {
            emit(WorkerResultKind.FAILURE)

            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.UNKNOWN, outcome.errorType)
            assertEquals(true, outcome.isTerminal)
        }

    @Test
    fun `throwing fallback warning cannot break emission`() =
        runTest {
            telemetry.emitFailure = RuntimeException("emit sink broken")
            val sink = ThrowingSink(warningFailure = RuntimeException("warning sink broken"))

            withSink(sink) {
                emit(
                    WorkerResultKind.FAILURE,
                    pendingFailure = WorkerFailureContext(OperationErrorType.UNKNOWN, "test_failed"),
                )
                emit(WorkerResultKind.RETRY)
            }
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
