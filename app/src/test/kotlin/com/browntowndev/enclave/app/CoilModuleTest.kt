package com.browntowndev.enclave.app

import com.browntowndev.enclave.core.crashboundary.BoundarySite
import com.browntowndev.enclave.core.crashboundary.UnexpectedFailure
import com.browntowndev.enclave.core.testing.FakeCrashBoundary
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CoilModuleTest {
    @Test
    fun `provideExceptionalFailureRecorder logs locally and delegates as GLOBAL_HANDLER`() {
        val loggingPort = FakeLoggingPort()
        val crashBoundary = FakeCrashBoundary()
        val failure = IllegalStateException("uncaught coroutine boom")
        val recorder = CoilModule.provideExceptionalFailureRecorder(loggingPort, crashBoundary)

        recorder.record("GlobalErrorHandler", "Uncaught coroutine exception", failure)

        assertEquals(
            listOf(FakeLoggingPort.ErrorCall("GlobalErrorHandler", "Uncaught coroutine exception", failure)),
            loggingPort.errorCalls,
        )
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
