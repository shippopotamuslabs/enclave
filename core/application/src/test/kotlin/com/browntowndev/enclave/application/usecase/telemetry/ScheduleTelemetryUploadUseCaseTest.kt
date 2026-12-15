package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.core.testing.FakeTelemetryUploadSchedulerPort
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** ENC-786: the use case is a pure delegation to [FakeTelemetryUploadSchedulerPort]. */
class ScheduleTelemetryUploadUseCaseTest {
    @Test
    fun `invoke schedules exactly once on the port`() {
        val port = FakeTelemetryUploadSchedulerPort()
        val useCase = ScheduleTelemetryUploadUseCase(port)

        useCase()

        assertEquals(1, port.scheduleCallCount)
        assertEquals(0, port.cancelCallCount)
        assertEquals(0, port.triggerImmediateUploadCallCount)
    }

    @Test
    fun `each invoke schedules again`() {
        val port = FakeTelemetryUploadSchedulerPort()
        val useCase = ScheduleTelemetryUploadUseCase(port)

        useCase()
        useCase()

        assertEquals(2, port.scheduleCallCount)
    }
}
