package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.TelemetryDecodeResult
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.decode
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryAppVersion
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryInstallIdHash
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySessionId
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OperationOutcomePersistenceTest {
    private fun successOutcome(): OperationOutcome =
        OperationOutcome(
            eventId = TelemetryEventId("evt-op-success"),
            timestampMs = 1_717_000_000_000L,
            operationName = OperationName("model.download"),
            outcome = OperationOutcomeKind.SUCCESS,
            latencyMs = 250L,
        )

    private fun expectedFailureOutcome(): OperationOutcome =
        OperationOutcome(
            eventId = TelemetryEventId("evt-op-expected"),
            timestampMs = 1_717_000_000_100L,
            operationName = OperationName("model.download"),
            outcome = OperationOutcomeKind.FAILURE,
            errorType = OperationErrorType.SHA256_MISMATCH,
            latencyMs = 900L,
            retryAttempt = 2,
            isTerminal = false,
            correlationId = CorrelationId("AB3D-EFGH"),
        )

    private fun exceptionalFailureOutcome(): OperationOutcome =
        OperationOutcome(
            eventId = TelemetryEventId("evt-op-exceptional"),
            timestampMs = 1_717_000_000_200L,
            operationName = OperationName("cloud.sync"),
            outcome = OperationOutcomeKind.FAILURE,
            errorType = OperationErrorType.UNKNOWN,
            isTerminal = true,
        )

    @Test
    fun `success outcome round-trips through entity with INFO severity`() {
        val outcome = successOutcome()

        val entity = outcome.toEntity()

        assertEquals("evt-op-success", entity.id)
        assertEquals("OPERATION_OUTCOME", entity.eventType)
        assertEquals("INFO", entity.severity)
        assertEquals(outcome, (entity.decode() as TelemetryDecodeResult.Decoded).event)
    }

    @Test
    fun `expected failure with all optional fields round-trips with WARNING severity`() {
        val outcome = expectedFailureOutcome()

        val entity = outcome.toEntity()

        assertEquals("WARNING", entity.severity)
        assertEquals(outcome, (entity.decode() as TelemetryDecodeResult.Decoded).event)
    }

    @Test
    fun `exceptional failure round-trips with ERROR severity`() {
        val outcome = exceptionalFailureOutcome()

        val entity = outcome.toEntity()

        assertEquals("ERROR", entity.severity)
        assertEquals(outcome, (entity.decode() as TelemetryDecodeResult.Decoded).event)
    }

    @Test
    fun `unknown event kind fails like its siblings`() {
        val entity =
            TelemetryEventEntity(
                id = "evt-unknown",
                eventType = "SOMETHING_ELSE",
                timestampMs = 1L,
                severity = "INFO",
                payloadJson = "{}",
            )

        assertThrows(IllegalStateException::class.java) { (entity.decode() as TelemetryDecodeResult.Decoded).event }
    }

    @Test
    fun `unknown error type and outcome codes decode to bounded fail-closed fallbacks`() {
        val entity =
            TelemetryEventEntity(
                id = "evt-op-unknown-codes",
                eventType = "OPERATION_OUTCOME",
                timestampMs = 5L,
                severity = "WARNING",
                payloadJson =
                    """{"eventId":"evt-op-unknown-codes","timestampMs":5,"operationName":"model.download","outcome":"bogus","failureClass":"EXPECTED","errorType":"not_a_real_code"}""",
            )

        val domain = (entity.decode() as TelemetryDecodeResult.Decoded).event as OperationOutcome

        assertEquals(OperationOutcomeKind.FAILURE, domain.outcome)
        assertEquals(OperationErrorType.UNKNOWN, domain.errorType)
        assertEquals(FailureClassification.EXCEPTIONAL, domain.effectiveFailureClass)
    }
}
