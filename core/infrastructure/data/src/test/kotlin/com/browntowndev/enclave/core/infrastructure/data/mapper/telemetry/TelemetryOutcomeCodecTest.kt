package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult
import com.browntowndev.enclave.domain.model.telemetry.CheckTrigger
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.DecisionConfigId
import com.browntowndev.enclave.domain.model.telemetry.DecisionDenialKind
import com.browntowndev.enclave.domain.model.telemetry.DecisionFailureReason
import com.browntowndev.enclave.domain.model.telemetry.DecisionPinning
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.DocumentPathVerdict
import com.browntowndev.enclave.domain.model.telemetry.EntitlementStateKind
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.GateBlockReason
import com.browntowndev.enclave.domain.model.telemetry.GraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.StateTransitionCause
import com.browntowndev.enclave.domain.model.telemetry.TelemetryAppVersion
import com.browntowndev.enclave.domain.model.telemetry.TelemetryBaseUrl
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryExceptionClass
import com.browntowndev.enclave.domain.model.telemetry.TelemetryExceptionMessage
import com.browntowndev.enclave.domain.model.telemetry.TelemetryInstallIdHash
import com.browntowndev.enclave.domain.model.telemetry.TelemetryMetricName
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderName
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySessionId
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.TelemetryToolName
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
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
            errorType = OperationErrorType.RATE_LIMITED,
        )

    private fun toolOutcome() =
        ToolOutcome(
            eventId = TelemetryEventId("evt-tool-codec"),
            timestampMs = 1_717_000_000_100L,
            toolName = TelemetryToolName("web_search"),
            latencyMs = 55L,
            success = false,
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
    fun `decision trace outcome round-trips`() {
        val outcome =
            DecisionTraceOutcome(
                eventId = TelemetryEventId("evt-decision-codec"),
                timestampMs = 1_717_000_000_400L,
                point = DecisionTracePoint.TURN_INPUTS,
                surface = DecisionSurface.CHAT_TURN,
                correlationId = CorrelationId("corr-1"),
                entitlementStateKind = EntitlementStateKind.ENTITLED,
                previousStateKind = EntitlementStateKind.CHECKING,
                cacAccess = CacAccess.Live,
                probeResult = EndpointProbeResult.REACHABLE_LIVE,
                configId = DecisionConfigId("cfg-1"),
                modelId = TelemetryModelId("test-model"),
                isLocal = false,
                settled = true,
                pinning = DecisionPinning.NONE,
                verdict = DocumentPathVerdict.CAC_DOCUMENT_PATH,
                trigger = CheckTrigger.AUTH_STATE,
                generation = 3L,
                retryAttempt = 1,
                latencyMs = 42L,
                failureReason = DecisionFailureReason("timeout"),
                graceOutcome = GraceOutcome.WRITE_FAILURE,
                denialKind = DecisionDenialKind.SUBSCRIPTION_REQUIRED,
                transitionCause = StateTransitionCause.VERDICT_ENTITLED,
                gateAllowed = false,
                gateBlockReason = GateBlockReason.ENVIRONMENT_NOT_PUBLISHED,
            )

        assertEquals(outcome, outcome.toEntity().decodedEvent())
        assertEquals(TelemetrySeverity.INFO, outcome.severity)
    }

    @Test
    fun `legacy decision trace payload without gate fields decodes to null gate fields`() {
        val entity =
            TelemetryEventEntity(
                id = "evt-decision-legacy",
                eventType = "DECISION_TRACE_OUTCOME",
                timestampMs = 9L,
                severity = "INFO",
                payloadJson =
                    """{"eventId":"evt-decision-legacy","timestampMs":9,"point":"GATE_EXIT","surface":"SESSION_GATE"}""",
            )

        val domain = entity.decodedEvent() as DecisionTraceOutcome

        assertEquals(TelemetryEventId("evt-decision-legacy"), domain.eventId)
        assertNull(domain.gateAllowed)
        assertNull(domain.gateBlockReason)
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

    @Test
    fun `exceptional operation outcome scrubs truncates and round-trips exception identity`() {
        val longMessage = "boom token=glc_eyJvIjoiMTIzNDU2In0= " + "x".repeat(600)
        val outcome =
            OperationOutcome(
                eventId = TelemetryEventId("evt-op-ex"),
                timestampMs = 1_717_000_000_500L,
                operationName = OperationName("settings.github.connection.load"),
                outcome = OperationOutcomeKind.FAILURE,
                errorType = OperationErrorType.UNEXPECTED_FAILURE,
                exceptionClass = TelemetryExceptionClass("java.lang.IllegalStateException"),
                exceptionMessage = TelemetryExceptionMessage(longMessage),
            )

        val entity = outcome.toEntity()
        assertFalse(entity.payloadJson.contains("glc_eyJvIjoiMTIzNDU2In0="))
        val decoded = entity.decodedEvent() as OperationOutcome
        assertEquals("java.lang.IllegalStateException", decoded.exceptionClass?.value)
        assertEquals(TelemetryPiiScrubber.MAX_EXCEPTION_MESSAGE_CHARS, decoded.exceptionMessage?.value?.length)
        assertTrue(decoded.exceptionMessage?.value?.startsWith("boom ") == true)
    }

    @Test
    fun `expected operation outcome drops exception identity leaving encoded payload unchanged`() {
        val base =
            OperationOutcome(
                eventId = TelemetryEventId("evt-op-exp"),
                timestampMs = 1_717_000_000_600L,
                operationName = OperationName("model.download"),
                outcome = OperationOutcomeKind.FAILURE,
                errorType = OperationErrorType.NETWORK_TIMEOUT,
            )
        val withException =
            base.copy(
                exceptionClass = TelemetryExceptionClass("java.net.SocketTimeoutException"),
                exceptionMessage = TelemetryExceptionMessage("timed out"),
            )

        assertEquals(base.toEntity().payloadJson, withException.toEntity().payloadJson)
        assertNull((withException.toEntity().decodedEvent() as OperationOutcome).exceptionClass)
        assertNull((withException.toEntity().decodedEvent() as OperationOutcome).exceptionMessage)
    }
}
