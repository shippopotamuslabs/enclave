package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeExceptionalFailurePort
import com.browntowndev.enclave.core.testing.FakeTelemetryUploadSchedulerPort
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * ENC-786: [ObserveAutomaticErrorTrackingUseCase] keeps exceptional-failure
 * tracking and the upload schedule in step with the consent gate. Moved
 * from the former :app telemetry coordinator with the use case.
 */
class ObserveAutomaticErrorTrackingUseCaseTest {
    private val gate = FakeAutomaticErrorTrackingGate(enabled = true)
    private val exceptionalFailurePort = FakeExceptionalFailurePort()
    private val telemetryUploadScheduler = FakeTelemetryUploadSchedulerPort()
    private val useCase =
        ObserveAutomaticErrorTrackingUseCase(gate, exceptionalFailurePort, telemetryUploadScheduler)

    @Test
    fun `start applies the current gate state`() =
        runTest {
            useCase.start(backgroundScope)
            advanceUntilIdle()

            assertEquals(listOf(true), exceptionalFailurePort.trackingEnabledCalls)
            assertEquals(1, telemetryUploadScheduler.scheduleCallCount)
            assertEquals(0, telemetryUploadScheduler.cancelCallCount)
        }

    @Test
    fun `gate turning off disables tracking and cancels the schedule`() =
        runTest {
            useCase.start(backgroundScope)
            advanceUntilIdle()

            gate.enabled = false
            advanceUntilIdle()

            assertEquals(listOf(true, false), exceptionalFailurePort.trackingEnabledCalls)
            assertEquals(1, telemetryUploadScheduler.scheduleCallCount)
            assertEquals(1, telemetryUploadScheduler.cancelCallCount)
        }

    @Test
    fun `gate starting off disables tracking and cancels the schedule`() =
        runTest {
            val offGate = FakeAutomaticErrorTrackingGate(enabled = false)
            val offUseCase =
                ObserveAutomaticErrorTrackingUseCase(
                    offGate,
                    exceptionalFailurePort,
                    telemetryUploadScheduler,
                )

            offUseCase.start(backgroundScope)
            advanceUntilIdle()

            assertEquals(listOf(false), exceptionalFailurePort.trackingEnabledCalls)
            assertEquals(0, telemetryUploadScheduler.scheduleCallCount)
            assertEquals(1, telemetryUploadScheduler.cancelCallCount)
        }
}
