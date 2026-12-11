package com.browntowndev.enclave.core.infrastructure.inference.telemetry

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InferenceOutcomeTelemetryTest {
    // ENC-315: a failed outcome emit is surfaced once via the caller's logging
    // port instead of vanishing inside runCatching.
    @Test
    fun `emit failure warns through logging port exactly once`() =
        runTest {
            val loggingPort = FakeLoggingPort()
            val telemetryPort =
                FakeTelemetryEventPort().apply { emitFailure = IllegalStateException("db exploded") }

            telemetryPort.emitInferenceExecutionOutcome(
                startedAtMs = 0L,
                provider = "OpenAI",
                modelId = "gpt-test",
                success = false,
                errorMessage = "rate limited",
                loggingPort = loggingPort,
            )

            assertEquals(1, loggingPort.warningCalls.size)
            assertEquals("InferenceOutcomeTelemetry", loggingPort.warningCalls.single().first)
            assertTrue(
                loggingPort.warningCalls
                    .single()
                    .second
                    .contains("db exploded"),
            )
        }
}
