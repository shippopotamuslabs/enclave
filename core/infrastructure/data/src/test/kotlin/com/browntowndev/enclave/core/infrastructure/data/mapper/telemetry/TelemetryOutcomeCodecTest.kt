package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class TelemetryOutcomeCodecTest {
    private fun TelemetryEventEntity.decodedEvent(): Any = (decode() as TelemetryDecodeResult.Decoded).event

    private fun inferenceOutcome() =
        InferenceOutcome(
            eventId = "evt-inf-codec",
            timestampMs = 1_717_000_000_000L,
            provider = "OpenAI",
            modelId = "gpt-test",
            latencyMs = 120L,
            tokenCount = 42,
            costUsd = BigDecimal("0.01"),
            success = false,
            errorMessage = "rate limited",
            severity = TelemetrySeverity.WARNING,
            failureClass = FailureClassification.EXPECTED,
            errorType = OperationErrorType.RATE_LIMITED,
        )

    private fun toolOutcome() =
        ToolOutcome(
            eventId = "evt-tool-codec",
            timestampMs = 1_717_000_000_100L,
            toolName = "web_search",
            latencyMs = 55L,
            success = false,
            errorMessage = "network down",
            severity = TelemetrySeverity.WARNING,
            provider = "Tavily",
            modelId = "m1",
            failureClass = FailureClassification.EXCEPTIONAL,
            errorType = OperationErrorType.NETWORK_OFFLINE,
        )

    @Test
    fun `inference outcome with failure fields round-trips`() {
        val outcome = inferenceOutcome()

        assertEquals(outcome, outcome.toEntity().decodedEvent())
    }

    @Test
    fun `tool outcome with failure fields round-trips`() {
        val outcome = toolOutcome()

        assertEquals(outcome, outcome.toEntity().decodedEvent())
    }

    @Test
    fun `inference outcome without failure fields round-trips with nulls`() {
        val outcome =
            inferenceOutcome().copy(
                failureClass = null,
                errorType = null,
            )

        assertEquals(outcome, outcome.toEntity().decodedEvent())
    }

    @Test
    fun `legacy inference payload without failure fields decodes nulls`() {
        val entity =
            TelemetryEventEntity(
                id = "evt-inf-legacy",
                eventType = "INFERENCE_OUTCOME",
                timestampMs = 5L,
                severity = "WARNING",
                payloadJson =
                    """{"eventId":"evt-inf-legacy","timestampMs":5,"provider":"OpenAI","modelId":"m","latencyMs":1,"success":false,"errorMessage":"boom","severity":"WARNING"}""",
            )

        val domain = entity.decodedEvent() as InferenceOutcome

        assertNull(domain.failureClass)
        assertNull(domain.errorType)
    }

    @Test
    fun `legacy tool payload without failure fields decodes nulls`() {
        val entity =
            TelemetryEventEntity(
                id = "evt-tool-legacy",
                eventType = "TOOL_OUTCOME",
                timestampMs = 6L,
                severity = "WARNING",
                payloadJson =
                    """{"eventId":"evt-tool-legacy","timestampMs":6,"toolName":"web_search","latencyMs":1,"success":false,"severity":"WARNING"}""",
            )

        val domain = entity.decodedEvent() as ToolOutcome

        assertNull(domain.failureClass)
        assertNull(domain.errorType)
    }

    @Test
    fun `unknown failure codes decode to bounded fallbacks`() {
        val entity =
            TelemetryEventEntity(
                id = "evt-inf-unknown",
                eventType = "INFERENCE_OUTCOME",
                timestampMs = 7L,
                severity = "WARNING",
                payloadJson =
                    """{"eventId":"evt-inf-unknown","timestampMs":7,"provider":"OpenAI","modelId":"m","latencyMs":1,"success":false,"severity":"WARNING","failureClass":"BOGUS","errorType":"not_a_real_code"}""",
            )

        val domain = entity.decodedEvent() as InferenceOutcome

        assertNull(domain.failureClass)
        assertEquals(OperationErrorType.UNKNOWN, domain.errorType)
    }
}
