package com.browntowndev.enclave.domain.model.telemetry

import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OperationOutcomeTest {
    private fun outcome(
        kind: OperationOutcomeKind,
        errorType: OperationErrorType? = null,
    ): OperationOutcome =
        OperationOutcome(
            eventId = TelemetryEventId("evt-1"),
            timestampMs = 1L,
            operationName = OperationName("model.download"),
            outcome = kind,
            errorType = errorType,
        )

    @Test
    fun `success derives INFO severity and no failure class`() {
        val outcome = outcome(OperationOutcomeKind.SUCCESS)

        assertEquals(TelemetrySeverity.INFO, outcome.severity)
        assertNull(outcome.effectiveFailureClass)
    }

    @Test
    fun `expected error type derives WARNING severity and EXPECTED failure class`() {
        val outcome = outcome(OperationOutcomeKind.FAILURE, OperationErrorType.NETWORK_TIMEOUT)

        assertEquals(TelemetrySeverity.WARNING, outcome.severity)
        assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
    }

    @Test
    fun `exceptional error type derives ERROR severity and EXCEPTIONAL failure class`() {
        val outcome = outcome(OperationOutcomeKind.FAILURE, OperationErrorType.UNEXPECTED_FAILURE)

        assertEquals(TelemetrySeverity.ERROR, outcome.severity)
        assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
    }

    @Test
    fun `UNKNOWN and missing error type fail closed to EXCEPTIONAL`() {
        val missing = outcome(OperationOutcomeKind.FAILURE, errorType = null)
        assertEquals(TelemetrySeverity.ERROR, missing.severity)
        assertEquals(FailureClassification.EXCEPTIONAL, missing.effectiveFailureClass)

        val unknown = outcome(OperationOutcomeKind.FAILURE, errorType = OperationErrorType.UNKNOWN)
        assertEquals(TelemetrySeverity.ERROR, unknown.severity)
        assertEquals(FailureClassification.EXCEPTIONAL, unknown.effectiveFailureClass)
    }

    @Test
    fun `every OperationErrorType owns its expected or exceptional classification`() {
        val expectedTypes =
            setOf(
                OperationErrorType.NETWORK_TIMEOUT,
                OperationErrorType.NETWORK_OFFLINE,
                OperationErrorType.HTTP_4XX,
                OperationErrorType.HTTP_5XX,
                OperationErrorType.RATE_LIMITED,
                OperationErrorType.SHA256_MISMATCH,
                OperationErrorType.INSUFFICIENT_STORAGE,
                OperationErrorType.AUTH_UNAUTHENTICATED,
                OperationErrorType.AUTH_NOT_ENTITLED,
                OperationErrorType.VALIDATION_FAILED,
                OperationErrorType.RESOURCE_NOT_FOUND,
                OperationErrorType.MODEL_NOT_READY,
                OperationErrorType.CANCELED_BY_POLICY,
                OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED,
                OperationErrorType.TRANSIENT_RETRY,
                OperationErrorType.CLOUD_STEER_CLEAR_MISSED,
                OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_BLANK,
                OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_NOT_ACCEPTING,
                OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_ALREADY_PENDING,
                OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_ALREADY_CONSUMED,
                OperationErrorType.CLOUD_STEER_FOLD_COPY_COUNT_MISMATCH,
                OperationErrorType.CLOUD_STEER_NO_TURN_KEY,
                OperationErrorType.CLOUD_STEER_NO_FEED,
                OperationErrorType.CLOUD_STEER_CONSUME_RETURNED_FALSE,
                OperationErrorType.CLOUD_STEER_ROLLBACK_RETURNED_FALSE,
            )
        val exceptionalTypes =
            setOf(
                OperationErrorType.UNEXPECTED_FAILURE,
                OperationErrorType.UNKNOWN,
            )
        assertEquals(OperationErrorType.entries.toSet(), expectedTypes + exceptionalTypes)
        expectedTypes.forEach { assertEquals(FailureClassification.EXPECTED, it.failureClass, it.name) }
        exceptionalTypes.forEach { assertEquals(FailureClassification.EXCEPTIONAL, it.failureClass, it.name) }
    }

    @Test
    fun `inference and tool outcomes derive effectiveFailureClass from errorType`() {
        val infOk =
            InferenceOutcome(
                eventId = TelemetryEventId("evt-inf-ok"),
                timestampMs = 1L,
                provider = TelemetryProviderName("OpenAI"),
                modelId = TelemetryModelId("gpt"),
                latencyMs = 10L,
                tokenCount = null,
                costUsd = null,
                success = true,
            )
        assertNull(infOk.effectiveFailureClass)
        assertEquals(TelemetrySeverity.INFO, infOk.severity)

        val infExpected = infOk.copy(success = false, errorType = OperationErrorType.RATE_LIMITED)
        assertEquals(FailureClassification.EXPECTED, infExpected.effectiveFailureClass)
        assertEquals(TelemetrySeverity.WARNING, infExpected.severity)

        val infMissing = infOk.copy(success = false, errorType = null)
        assertEquals(FailureClassification.EXCEPTIONAL, infMissing.effectiveFailureClass)
        assertEquals(TelemetrySeverity.ERROR, infMissing.severity)

        val toolOk =
            ToolOutcome(
                eventId = TelemetryEventId("evt-tool-ok"),
                timestampMs = 1L,
                toolName = TelemetryToolName("search"),
                latencyMs = 5L,
                success = true,
            )
        assertNull(toolOk.effectiveFailureClass)
        assertEquals(TelemetrySeverity.INFO, toolOk.severity)

        val toolExpected = toolOk.copy(success = false, errorType = OperationErrorType.NETWORK_OFFLINE)
        assertEquals(FailureClassification.EXPECTED, toolExpected.effectiveFailureClass)
        assertEquals(TelemetrySeverity.WARNING, toolExpected.severity)

        val toolMissing = toolOk.copy(success = false, errorType = null)
        assertEquals(FailureClassification.EXCEPTIONAL, toolMissing.effectiveFailureClass)
        assertEquals(TelemetrySeverity.ERROR, toolMissing.severity)
    }

    @Test
    fun `trace span contracts expose typed attributes and wire names`() {
        assertEquals("agent.turn", SpanKind.AGENT_TURN.wireName)
        assertEquals("proxy.request", SpanKind.PROXY_REQUEST.wireName)
        assertEquals("outbox.flush", SpanKind.OUTBOX_FLUSH.wireName)

        val span =
            TraceSpan(
                kind = SpanKind.AGENT_TURN,
                attributes =
                    listOf(
                        SpanAttribute.Operation(OperationName("agent.turn")),
                        SpanAttribute.Provider(TelemetryProviderName("OpenAI")),
                        SpanAttribute.Model(TelemetryModelId("gpt")),
                        SpanAttribute.Outcome(OperationOutcomeKind.SUCCESS),
                        SpanAttribute.ErrorType(OperationErrorType.RATE_LIMITED),
                        SpanAttribute.LatencyMs(42L),
                        SpanAttribute.RetryAttempt(1),
                        SpanAttribute.TokenCount(128),
                        SpanAttribute.IsTerminal(true),
                    ),
            )
        assertEquals(SpanKind.AGENT_TURN, span.kind)
        assertEquals(9, span.attributes.size)
    }

    @Test
    fun `error type codes are lowercase snake_case and round-trip by code`() {
        OperationErrorType.entries.forEach { type ->
            assertEquals(type, OperationErrorType.fromCode(type.code))
            assertTrue(type.code.all { it.isLowerCase() || it.isDigit() || it == '_' })
        }
        assertEquals(OperationErrorType.UNKNOWN, OperationErrorType.fromCode("not_a_real_code"))
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, OperationErrorType.fromCode("network_timeout"))
        assertEquals(OperationErrorType.SHA256_MISMATCH, OperationErrorType.fromCode("sha256_mismatch"))
    }

    @Test
    fun `error type maps http status to bounded taxonomy`() {
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, OperationErrorType.fromHttpStatus(401))
        assertEquals(OperationErrorType.RATE_LIMITED, OperationErrorType.fromHttpStatus(429))
        assertEquals(OperationErrorType.HTTP_4XX, OperationErrorType.fromHttpStatus(404))
        assertEquals(OperationErrorType.HTTP_5XX, OperationErrorType.fromHttpStatus(503))
        assertEquals(OperationErrorType.UNKNOWN, OperationErrorType.fromHttpStatus(null))
    }

    @Test
    fun `embedding model not ready maps to MODEL_NOT_READY outcome failure reason`() {
        val failure = EmbeddingModelNotReadyException("Utility ONNX unsupported on this ABI [x86_64]")

        assertEquals(OperationErrorType.MODEL_NOT_READY, failure.outcomeFailureReason().errorType)
        assertEquals(OperationErrorType.MODEL_NOT_READY, typedSignalOperationErrorType(failure))
        assertEquals(
            OperationErrorType.MODEL_NOT_READY,
            typedSignalOperationErrorType(IllegalStateException("wrapped", failure)),
        )
        assertEquals(FailureClassification.EXPECTED, OperationErrorType.MODEL_NOT_READY.failureClass)
        assertEquals("model_not_ready", OperationErrorType.MODEL_NOT_READY.code)
    }

    @Test
    fun `outcome kind codes round-trip and unknown codes decode as failure`() {
        assertEquals("success", OperationOutcomeKind.SUCCESS.code)
        assertEquals("failure", OperationOutcomeKind.FAILURE.code)
        assertEquals(OperationOutcomeKind.SUCCESS, OperationOutcomeKind.fromCode("success"))
        assertEquals(OperationOutcomeKind.FAILURE, OperationOutcomeKind.fromCode("bogus"))
    }
}
