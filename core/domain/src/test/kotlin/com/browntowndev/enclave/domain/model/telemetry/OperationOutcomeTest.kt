package com.browntowndev.enclave.domain.model.telemetry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OperationOutcomeTest {
    private fun outcome(
        kind: OperationOutcomeKind,
        failureClass: FailureClassification? = null,
    ): OperationOutcome =
        OperationOutcome(
            eventId = "evt-1",
            timestampMs = 1L,
            operationName = "model.download",
            outcome = kind,
            failureClass = failureClass,
        )

    @Test
    fun `success derives INFO severity and no failure class`() {
        val outcome = outcome(OperationOutcomeKind.SUCCESS)

        assertEquals(TelemetrySeverity.INFO, outcome.severity)
        assertNull(outcome.effectiveFailureClass)
    }

    @Test
    fun `expected failure derives WARNING severity`() {
        val outcome = outcome(OperationOutcomeKind.FAILURE, FailureClassification.EXPECTED)

        assertEquals(TelemetrySeverity.WARNING, outcome.severity)
        assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
    }

    @Test
    fun `exceptional failure derives ERROR severity`() {
        val outcome = outcome(OperationOutcomeKind.FAILURE, FailureClassification.EXCEPTIONAL)

        assertEquals(TelemetrySeverity.ERROR, outcome.severity)
        assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
    }

    @Test
    fun `failure without classification defaults to exceptional`() {
        val outcome = outcome(OperationOutcomeKind.FAILURE, failureClass = null)

        assertEquals(TelemetrySeverity.ERROR, outcome.severity)
        assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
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
    fun `outcome kind codes round-trip and unknown codes decode as failure`() {
        assertEquals("success", OperationOutcomeKind.SUCCESS.code)
        assertEquals("failure", OperationOutcomeKind.FAILURE.code)
        assertEquals(OperationOutcomeKind.SUCCESS, OperationOutcomeKind.fromCode("success"))
        assertEquals(OperationOutcomeKind.FAILURE, OperationOutcomeKind.fromCode("bogus"))
    }
}
