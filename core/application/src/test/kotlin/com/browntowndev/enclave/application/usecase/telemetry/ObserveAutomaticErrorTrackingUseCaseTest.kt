package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeExceptionalFailurePort
import com.browntowndev.enclave.core.testing.FakeTelemetryUploadSchedulerPort
import kotlinx.coroutines.test.TestScope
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
            // backgroundScope tasks are not driven by the test scope's
            // advanceUntilIdle(), so hand the use case a standalone
            // TestScope on the same scheduler and advance THAT scope.
            val collectionScope = TestScope(testScheduler)
            useCase.start(collectionScope)
            collectionScope.advanceUntilIdle()

            assertEquals(listOf(true), exceptionalFailurePort.trackingEnabledCalls)
            assertEquals(1, telemetryUploadScheduler.scheduleCallCount)
            assertEquals(0, telemetryUploadScheduler.cancelCallCount)
        }

    @Test
    fun `gate turning off disables tracking and cancels the schedule`() =
        runTest {
            val collectionScope = TestScope(testScheduler)
            useCase.start(collectionScope)
            collectionScope.advanceUntilIdle()

            gate.enabled = false
            collectionScope.advanceUntilIdle()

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

            val collectionScope = TestScope(testScheduler)
            offUseCase.start(collectionScope)
            collectionScope.advanceUntilIdle()

            assertEquals(listOf(false), exceptionalFailurePort.trackingEnabledCalls)
            assertEquals(0, telemetryUploadScheduler.scheduleCallCount)
            assertEquals(1, telemetryUploadScheduler.cancelCallCount)
        }
}
