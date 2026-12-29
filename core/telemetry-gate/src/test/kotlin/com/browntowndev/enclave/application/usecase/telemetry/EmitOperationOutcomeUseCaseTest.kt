package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EmitOperationOutcomeUseCaseTest {
    @Test
    fun `invoke forwards the outcome to the telemetry port unchanged`() =
        runTest {
            val port = RecordingTelemetryEventPort()
            val useCase = EmitOperationOutcomeUseCase(port)
            val outcome =
                OperationOutcome(
                    eventId = TelemetryEventId("evt-1"),
                    timestampMs = 42L,
                    operationName = OperationName("chat.export.artifacts"),
                    outcome = OperationOutcomeKind.SUCCESS,
                )

            useCase(outcome)

            assertEquals(listOf(outcome), port.emittedOperationOutcomes)
        }
}
