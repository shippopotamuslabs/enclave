package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacIdleSessionSchedulerPort
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Recording [CacIdleSessionSchedulerPort] fake for this test. */
private class FakeCacIdleSessionSchedulerPort : CacIdleSessionSchedulerPort {
    var schedulePeriodicCheckCallCount = 0
        private set

    override fun schedulePeriodicCheck() {
        schedulePeriodicCheckCallCount++
    }
}

/** ENC-786: the use case is a pure delegation to the scheduler port. */
class ScheduleCacIdleSessionCheckUseCaseTest {
    @Test
    fun `invoke schedules the periodic check exactly once on the port`() {
        val port = FakeCacIdleSessionSchedulerPort()
        val useCase = ScheduleCacIdleSessionCheckUseCase(port)

        useCase()

        assertEquals(1, port.schedulePeriodicCheckCallCount)
    }

    @Test
    fun `each invoke schedules again`() {
        val port = FakeCacIdleSessionSchedulerPort()
        val useCase = ScheduleCacIdleSessionCheckUseCase(port)

        useCase()
        useCase()

        assertEquals(2, port.schedulePeriodicCheckCallCount)
    }
}
