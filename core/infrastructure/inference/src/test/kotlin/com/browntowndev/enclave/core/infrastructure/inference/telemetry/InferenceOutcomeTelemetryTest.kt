package com.browntowndev.enclave.core.infrastructure.inference.telemetry

import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InferenceOutcomeTelemetryTest {
    // ENC-315: a failed outcome emit is surfaced once via DebugLog instead
    // of vanishing inside runCatching.
    @Test
    fun `emit failure warns through logging port exactly once`() =
        runTest {
            withRecordingDebugLog { logging ->
                val telemetryPort =
                    FakeTelemetry().apply { emitFailure = IllegalStateException("db exploded") }

                telemetryPort.emitInferenceExecutionOutcome(
                    startedAtMs = 0L,
                    provider = "OpenAI",
                    modelId = "gpt-test",
                    success = false,
                )

                assertEquals(1, logging.warningCalls.size)
                assertEquals("InferenceOutcomeTelemetry", logging.warningCalls.single().first)
                assertTrue(
                    logging.warningCalls
                        .single()
                        .second
                        .contains("db exploded"),
                )
            }
        }

    // ENC-843: the caller's typed error signal reaches the emitted outcome.
    @Test
    fun `error type passes through to the emitted inference outcome`() =
        runTest {
            val telemetryPort = FakeTelemetry()

            telemetryPort.emitInferenceExecutionOutcome(
                startedAtMs = 0L,
                provider = "OpenAI",
                modelId = "gpt-test",
                success = false,
                errorType = OperationErrorType.NETWORK_OFFLINE,
            )

            val outcome = telemetryPort.emittedEvents.filterIsInstance<InferenceOutcome>().single()
            assertEquals(OperationErrorType.NETWORK_OFFLINE, outcome.errorType)
            assertEquals(com.browntowndev.enclave.domain.model.telemetry.FailureClassification.EXPECTED, outcome.effectiveFailureClass)
        }

    @Test
    fun `sanitizeTelemetryProvider keeps host and base path without credentials or query`() {
        assertEquals(
            "https://openrouter.ai/api/v1",
            sanitizeTelemetryProvider("https://user:secret@openrouter.ai:443/api/v1/?api_key=sk-123#frag", "fallback"),
        )
        assertEquals(
            "https://us-central1-enclave-497101.cloudfunctions.net/inferenceProxy",
            sanitizeTelemetryProvider("https://us-central1-enclave-497101.cloudfunctions.net/inferenceProxy?token=abc", "provided"),
        )
        assertEquals(
            "http://localhost:8080/v1",
            sanitizeTelemetryProvider("http://localhost:8080/v1/", "fallback"),
        )
        assertEquals("local", sanitizeTelemetryProvider("LOCAL", "fallback"))
        assertEquals("fallback", sanitizeTelemetryProvider("not a url", "fallback"))
        assertEquals("fallback", sanitizeTelemetryProvider("   ", "fallback"))
    }
}
