package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EmitOperationOutcomeUseCaseTest {
    @Test
    fun `invoke forwards the outcome to the telemetry port unchanged`() =
        runTest {
            val port = FakeTelemetryEventPort()
            val useCase = EmitOperationOutcomeUseCase(port)
            val outcome =
                OperationOutcome(
                    eventId = "evt-1",
                    timestampMs = 42L,
                    operationName = "chat.export.artifacts",
                    outcome = OperationOutcomeKind.SUCCESS,
                )

            useCase(outcome)

            assertEquals(listOf(outcome), port.emittedOperationOutcomes)
        }
}
