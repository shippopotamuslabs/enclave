package com.browntowndev.enclave.core.infrastructure.inference.telemetry

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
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

    // ENC-843: the caller's typed error signal reaches the emitted outcome.
    @Test
    fun `error type passes through to the emitted inference outcome`() =
        runTest {
            val telemetryPort = FakeTelemetryEventPort()

            telemetryPort.emitInferenceExecutionOutcome(
                startedAtMs = 0L,
                provider = "OpenAI",
                modelId = "gpt-test",
                success = false,
                errorMessage = "offline",
                errorType = OperationErrorType.NETWORK_OFFLINE,
            )

            val outcome = telemetryPort.emittedInferenceOutcomes.single()
            assertEquals(OperationErrorType.NETWORK_OFFLINE, outcome.errorType)
            assertEquals(null, outcome.failureClass)
        }
}
