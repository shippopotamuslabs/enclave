package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.FakeTelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.TelemetryDecodeResult
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.decode
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryImpl
import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryCorrelationProvider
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

    @Test
    fun `repository buffers operation outcome when tracking enabled`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val repository =
                TelemetryEventRepositoryImpl(
                    TelemetryImpl(
                        dao,
                        FakeLoggingPort(),
                        FakeAutomaticErrorTrackingGate(enabled = true),
                        FakeTelemetryCorrelationProvider(),
                    ),
                )

            EmitOperationOutcomeUseCase(repository)(expectedFailureOutcome())

            assertEquals(1, dao.insertedEvents.size)
            val entity = dao.insertedEvents.single()
            assertEquals("OPERATION_OUTCOME", entity.eventType)
            assertEquals("WARNING", entity.severity)
            val stamped =
                expectedFailureOutcome().copy(
                    sessionId = TelemetrySessionId("test-session-id"),
                    installIdHash = TelemetryInstallIdHash("test-install-hash"),
                    appVersion = TelemetryAppVersion("test-version"),
                )
            assertEquals(stamped, (entity.decode() as TelemetryDecodeResult.Decoded).event)
        }

    @Test
    fun `repository drops operation outcome at persist when tracking opted out`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val repository =
                TelemetryEventRepositoryImpl(
                    TelemetryImpl(
                        dao,
                        FakeLoggingPort(),
                        FakeAutomaticErrorTrackingGate(enabled = false),
                        FakeTelemetryCorrelationProvider(),
                    ),
                )

            EmitOperationOutcomeUseCase(repository)(expectedFailureOutcome())

            assertTrue(dao.insertedEvents.isEmpty())
        }

    @Test
    fun `repository redacts secrets in operationName and correlationId before storage`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val repository =
                TelemetryEventRepositoryImpl(
                    TelemetryImpl(
                        dao,
                        FakeLoggingPort(),
                        FakeAutomaticErrorTrackingGate(enabled = true),
                        FakeTelemetryCorrelationProvider(),
                    ),
                )
            val outcome =
                expectedFailureOutcome().copy(
                    operationName = OperationName("token=glc_eyJvIjoiMTIzNDU2In0= user@example.com"),
                )

            EmitOperationOutcomeUseCase(repository)(outcome)

            val persisted = dao.insertedEvents.single()
            assertFalse(persisted.payloadJson.contains("glc_eyJvIjoiMTIzNDU2In0="))
            assertFalse(persisted.payloadJson.contains("user@example.com"))
        }
}
