package com.browntowndev.enclave.domain.model.telemetry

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
                OperationErrorType.CANCELED_BY_POLICY,
                OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED,
                OperationErrorType.TRANSIENT_RETRY,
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

}
