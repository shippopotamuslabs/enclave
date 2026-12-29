package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetryAppVersion
import com.browntowndev.enclave.domain.model.telemetry.TelemetryBaseUrl
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryInstallIdHash
import com.browntowndev.enclave.domain.model.telemetry.TelemetryMetricName
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderName
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySessionId
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.TelemetryToolName
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class TelemetryOutcomeCodecTest {
    private fun TelemetryEventEntity.decodedEvent(): TelemetryEvent = (decode() as TelemetryDecodeResult.Decoded).event

    private fun inferenceOutcome() =
        InferenceOutcome(
            eventId = TelemetryEventId("evt-inf-codec"),
            timestampMs = 1_717_000_000_000L,
            provider = TelemetryProviderName("OpenAI"),
            modelId = TelemetryModelId("gpt-test"),
            latencyMs = 120L,
            tokenCount = 42,
            costUsd = BigDecimal("0.01"),
            success = false,
            severity = TelemetrySeverity.WARNING,
            errorType = OperationErrorType.RATE_LIMITED,
        )

    private fun toolOutcome() =
        ToolOutcome(
            eventId = TelemetryEventId("evt-tool-codec"),
            timestampMs = 1_717_000_000_100L,
            toolName = TelemetryToolName("web_search"),
            latencyMs = 55L,
            success = false,
            severity = TelemetrySeverity.WARNING,
            provider = TelemetryProviderName("Tavily"),
            modelId = TelemetryModelId("m1"),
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
    fun `operation outcome round-trips with value class wrappers`() {
        val outcome =
            OperationOutcome(
                eventId = TelemetryEventId("evt-op-codec"),
                timestampMs = 1_717_000_000_200L,
                operationName = OperationName("model.download"),
                outcome = OperationOutcomeKind.FAILURE,
                errorType = OperationErrorType.NETWORK_TIMEOUT,
                latencyMs = 900L,
                retryAttempt = 2,
                isTerminal = false,
                correlationId = CorrelationId("AB3D-EFGH"),
                sessionId = TelemetrySessionId("sess-1"),
                installIdHash = TelemetryInstallIdHash("hash-1"),
                appVersion = TelemetryAppVersion("1.2.3"),
            )

        assertEquals(outcome, outcome.toEntity().decodedEvent())
    }

    @Test
    fun `provider metric round-trips with value class wrappers`() {
        val metric =
            ProviderMetric(
                eventId = TelemetryEventId("evt-metric-codec"),
                timestampMs = 1_717_000_000_300L,
                provider = TelemetryProviderName("Anthropic"),
                metricName = TelemetryMetricName("cache_hit_rate"),
                metricValue = 0.75,
                severity = TelemetrySeverity.INFO,
                baseUrl = TelemetryBaseUrl("https://api.anthropic.com"),
            )

        assertEquals(metric, metric.toEntity().decodedEvent())
    }

    @Test
    fun `inference outcome without errorType round-trips with null and fails closed`() {
        val outcome = inferenceOutcome().copy(errorType = null)
        val decoded = outcome.toEntity().decodedEvent() as InferenceOutcome

        assertEquals(outcome, decoded)
        assertEquals(FailureClassification.EXCEPTIONAL, decoded.effectiveFailureClass)
    }

    @Test
    fun `legacy inference payload ignoring errorMessage and failureClass decodes cleanly`() {
        val entity =
            TelemetryEventEntity(
                id = "evt-inf-legacy",
                eventType = "INFERENCE_OUTCOME",
                timestampMs = 5L,
                severity = "WARNING",
                payloadJson =
                    """{"eventId":"evt-inf-legacy","timestampMs":5,"provider":"OpenAI","modelId":"m","latencyMs":1,"success":false,"errorMessage":"boom","failureClass":"EXPECTED","severity":"WARNING"}""",
            )

        val domain = entity.decodedEvent() as InferenceOutcome

        assertEquals(TelemetryEventId("evt-inf-legacy"), domain.eventId)
        assertNull(domain.errorType)
        assertEquals(FailureClassification.EXCEPTIONAL, domain.effectiveFailureClass)
    }

    @Test
    fun `legacy tool payload ignoring errorMessage and failureClass decodes cleanly`() {
        val entity =
            TelemetryEventEntity(
                id = "evt-tool-legacy",
                eventType = "TOOL_OUTCOME",
                timestampMs = 6L,
                severity = "WARNING",
                payloadJson =
                    """{"eventId":"evt-tool-legacy","timestampMs":6,"toolName":"web_search","latencyMs":1,"success":false,"errorMessage":"secret","failureClass":"EXPECTED","severity":"WARNING"}""",
            )

        val domain = entity.decodedEvent() as ToolOutcome

        assertEquals(TelemetryEventId("evt-tool-legacy"), domain.eventId)
        assertNull(domain.errorType)
        assertEquals(FailureClassification.EXCEPTIONAL, domain.effectiveFailureClass)
    }

    @Test
    fun `legacy operation payload ignoring errorMessage and failureClass decodes cleanly`() {
        val entity =
            TelemetryEventEntity(
                id = "evt-op-legacy",
                eventType = "OPERATION_OUTCOME",
                timestampMs = 8L,
                severity = "WARNING",
                payloadJson =
                    """{"eventId":"evt-op-legacy","timestampMs":8,"operationName":"model.download","outcome":"failure","failureClass":"EXPECTED","errorType":"network_timeout","errorMessage":"raw secret path /home/alice"}""",
            )

        val domain = entity.decodedEvent() as OperationOutcome

        assertEquals(TelemetryEventId("evt-op-legacy"), domain.eventId)
        assertEquals(OperationName("model.download"), domain.operationName)
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, domain.errorType)
        assertEquals(FailureClassification.EXPECTED, domain.effectiveFailureClass)
    }

    @Test
    fun `unknown errorType code decodes to UNKNOWN failing closed to EXCEPTIONAL`() {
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

        assertEquals(OperationErrorType.UNKNOWN, domain.errorType)
        assertEquals(FailureClassification.EXCEPTIONAL, domain.effectiveFailureClass)
    }
}
