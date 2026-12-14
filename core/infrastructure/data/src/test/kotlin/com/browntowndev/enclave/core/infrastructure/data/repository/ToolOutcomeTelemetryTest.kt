package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolOutcomeTelemetryTest {
    // ENC-315: a failed tool-outcome emit is surfaced once, never swallowed.
    @Test
    fun `emit failure warns through logging port exactly once`() =
        runTest {
            val loggingPort = FakeLoggingPort()
            val telemetryPort =
                FakeTelemetryEventPort().apply { emitFailure = IllegalStateException("db exploded") }

            telemetryPort.emitToolExecutionOutcome(
                startedAtMs = 0L,
                toolName = "web_search",
                success = false,
                errorMessage = "network error",
                loggingPort = loggingPort,
            )

            assertEquals(1, loggingPort.warningCalls.size)
            assertEquals("ToolOutcomeTelemetry", loggingPort.warningCalls.single().first)
            assertTrue(
                loggingPort.warningCalls
                    .single()
                    .second
                    .contains("db exploded"),
            )
        }

    // ENC-843: the caller's typed error signal reaches the emitted outcome.
    @Test
    fun `error type passes through to the emitted tool outcome`() =
        runTest {
            val telemetryPort = FakeTelemetryEventPort()

            telemetryPort.emitToolExecutionOutcome(
                startedAtMs = 0L,
                toolName = "web_search",
                success = false,
                errorMessage = "offline",
                errorType = OperationErrorType.NETWORK_OFFLINE,
            )

            val outcome = telemetryPort.emittedToolOutcomes.single()
            assertEquals(OperationErrorType.NETWORK_OFFLINE, outcome.errorType)
            assertEquals(null, outcome.failureClass)
        }

    @Test
    fun `error-coded results indicate failure and extract the code`() {
        val resultJson = """{"error":"cac_unauthorized","message":"Tell the user"}"""

        assertTrue(toolResultIndicatesFailure(resultJson))
        assertEquals("cac_unauthorized", toolResultErrorMessage(resultJson))
    }

    @Test
    fun `success false results still indicate failure`() {
        assertTrue(toolResultIndicatesFailure("""{"success":false,"error":"boom"}"""))
    }

    @Test
    fun `plain and null-error results do not indicate failure`() {
        assertTrue(!toolResultIndicatesFailure("""{"ok":true,"count":2}"""))
        assertTrue(!toolResultIndicatesFailure("""{"error":null}"""))
    }
}
