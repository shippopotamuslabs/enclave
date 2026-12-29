package com.browntowndev.enclave.app

import com.browntowndev.enclave.core.crashboundary.BoundarySite
import com.browntowndev.enclave.core.crashboundary.UnexpectedFailure
import com.browntowndev.enclave.core.testing.FakeCrashBoundary
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoilModuleTest {
    @Test
    fun `provideExceptionalFailureRecorder logs locally and delegates as GLOBAL_HANDLER`() {
        val crashBoundary = FakeCrashBoundary()
        val failure = IllegalStateException("uncaught coroutine boom")
        val recorder = CoilModule.provideExceptionalFailureRecorder(crashBoundary)

        withRecordingDebugLog { sink ->
            recorder.record("GlobalErrorHandler", "Uncaught coroutine exception", failure)

            assertEquals(
                listOf("GlobalErrorHandler" to "Uncaught coroutine exception"),
                sink.errorCalls,
            )
            assertTrue(sink.errorWithThrowableCalls.single().throwable.message.orEmpty().contains("uncaught coroutine boom"))
        }
        assertEquals(
            listOf(
                UnexpectedFailure(
                    site = BoundarySite.GLOBAL_HANDLER,
                    operation = OperationName("app.uncaught_coroutine"),
                    reason = OperationErrorType.UNEXPECTED_FAILURE,
                    throwable = failure,
                ),
            ),
            crashBoundary.recordedFailures,
        )
    }
}
