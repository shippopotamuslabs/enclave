package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.FakeTelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toDomain
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryCorrelationProvider
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OperationOutcomePersistenceTest {
    private fun successOutcome(): OperationOutcome =
        OperationOutcome(
            eventId = "evt-op-success",
            timestampMs = 1_717_000_000_000L,
            operationName = "model.download",
            outcome = OperationOutcomeKind.SUCCESS,
            latencyMs = 250L,
        )

    private fun expectedFailureOutcome(): OperationOutcome =
        OperationOutcome(
            eventId = "evt-op-expected",
            timestampMs = 1_717_000_000_100L,
            operationName = "model.download",
            outcome = OperationOutcomeKind.FAILURE,
            failureClass = FailureClassification.EXPECTED,
            errorType = OperationErrorType.SHA256_MISMATCH,
            errorMessage = "checksum mismatch",
            latencyMs = 900L,
            retryAttempt = 2,
            isTerminal = false,
            correlationId = "AB3D-EFGH",
        )

    private fun exceptionalFailureOutcome(): OperationOutcome =
        OperationOutcome(
            eventId = "evt-op-exceptional",
            timestampMs = 1_717_000_000_200L,
            operationName = "cloud.sync",
            outcome = OperationOutcomeKind.FAILURE,
            failureClass = FailureClassification.EXCEPTIONAL,
            errorType = OperationErrorType.UNKNOWN,
            errorMessage = "invariant broken",
            isTerminal = true,
        )

    @Test
    fun `success outcome round-trips through entity with INFO severity`() {
        val outcome = successOutcome()

        val entity = outcome.toEntity()

        assertEquals("evt-op-success", entity.id)
        assertEquals("OPERATION_OUTCOME", entity.eventType)
        assertEquals("INFO", entity.severity)
        assertEquals(outcome, entity.toDomain())
    }

    @Test
    fun `expected failure with all optional fields round-trips with WARNING severity`() {
        val outcome = expectedFailureOutcome()

        val entity = outcome.toEntity()

        assertEquals("WARNING", entity.severity)
        assertEquals(outcome, entity.toDomain())
    }

    @Test
    fun `exceptional failure round-trips with ERROR severity`() {
        val outcome = exceptionalFailureOutcome()

        val entity = outcome.toEntity()

        assertEquals("ERROR", entity.severity)
        assertEquals(outcome, entity.toDomain())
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

        assertThrows(IllegalStateException::class.java) { entity.toDomain() }
    }

    @Test
    fun `unknown error type and outcome codes decode to bounded fallbacks`() {
        val entity =
            TelemetryEventEntity(
                id = "evt-op-unknown-codes",
                eventType = "OPERATION_OUTCOME",
                timestampMs = 5L,
                severity = "WARNING",
                payloadJson =
                    """{"eventId":"evt-op-unknown-codes","timestampMs":5,"operationName":"model.download","outcome":"bogus","failureClass":"EXPECTED","errorType":"not_a_real_code"}""",
            )

        val domain = entity.toDomain() as OperationOutcome

        assertEquals(OperationOutcomeKind.FAILURE, domain.outcome)
        assertEquals(OperationErrorType.UNKNOWN, domain.errorType)
        assertEquals(FailureClassification.EXPECTED, domain.failureClass)
    }

    @Test
    fun `repository buffers operation outcome when tracking enabled`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val repository =
                TelemetryEventRepositoryImpl(
                    dao,
                    FakeLoggingPort(),
                    FakeAutomaticErrorTrackingGate(enabled = true),
                )

            repository.emitOperationOutcome(expectedFailureOutcome())

            assertEquals(1, dao.insertedEvents.size)
            val entity = dao.insertedEvents.single()
            assertEquals("OPERATION_OUTCOME", entity.eventType)
            assertEquals("WARNING", entity.severity)
            assertEquals(expectedFailureOutcome(), entity.toDomain())
        }

    @Test
    fun `repository drops operation outcome at persist when tracking opted out`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val repository =
                TelemetryEventRepositoryImpl(
                    dao,
                    FakeLoggingPort(),
                    FakeAutomaticErrorTrackingGate(enabled = false),
                )

            repository.emitOperationOutcome(expectedFailureOutcome())

            assertTrue(dao.insertedEvents.isEmpty())
        }

    @Test
    fun `repository redacts secrets in error message before storage`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val repository =
                TelemetryEventRepositoryImpl(
                    dao,
                    FakeLoggingPort(),
                    FakeAutomaticErrorTrackingGate(enabled = true),
                )
            val outcome =
                expectedFailureOutcome().copy(
                    errorMessage = "token=glc_eyJvIjoiMTIzNDU2In0= user@example.com",
                )

            repository.emitOperationOutcome(outcome)

            val persisted = dao.insertedEvents.single()
            assertFalse(persisted.payloadJson.contains("glc_eyJvIjoiMTIzNDU2In0="))
            assertFalse(persisted.payloadJson.contains("user@example.com"))
        }

    @Test
    fun `repository captures session and install correlation at persist time`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val repository =
                TelemetryEventRepositoryImpl(
                    dao,
                    FakeLoggingPort(),
                    FakeAutomaticErrorTrackingGate(enabled = true),
                    correlationProvider =
                        FakeTelemetryCorrelationProvider(
                            TelemetryCorrelationContext(
                                sessionId = "persist-session",
                                installIdHash = "persist-install-hash",
                                appVersion = "1.0.0",
                            ),
                        ),
                )

            repository.emitOperationOutcome(expectedFailureOutcome())

            val persisted = dao.insertedEvents.single().toDomain() as OperationOutcome
            assertEquals("persist-session", persisted.sessionId)
            assertEquals("persist-install-hash", persisted.installIdHash)
        }

    @Test
    fun `repository does not overwrite caller-set correlation`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val repository =
                TelemetryEventRepositoryImpl(
                    dao,
                    FakeLoggingPort(),
                    FakeAutomaticErrorTrackingGate(enabled = true),
                    correlationProvider =
                        FakeTelemetryCorrelationProvider(
                            TelemetryCorrelationContext(
                                sessionId = "live-session",
                                installIdHash = "live-install-hash",
                                appVersion = "1.0.0",
                            ),
                        ),
                )
            val outcome = expectedFailureOutcome().copy(sessionId = "caller-session")

            repository.emitOperationOutcome(outcome)

            val persisted = dao.insertedEvents.single().toDomain() as OperationOutcome
            assertEquals("caller-session", persisted.sessionId)
            assertEquals("live-install-hash", persisted.installIdHash)
        }
}
