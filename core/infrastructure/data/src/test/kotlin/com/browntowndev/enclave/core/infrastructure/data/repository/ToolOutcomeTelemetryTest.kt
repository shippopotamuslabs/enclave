package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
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
}
