package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeCrashCollectionConsentPort
import com.browntowndev.enclave.core.testing.FakeTelemetryUploadSchedulerPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * ENC-786 / ENC-1288 / ENC-1292: [ObserveAutomaticErrorTrackingUseCase] keeps
 * crash collection consent and the upload schedule in step with the resolved
 * consent gate without acting on a pre-load default placeholder.
 */
class ObserveAutomaticErrorTrackingUseCaseTest {
    private val gate = FakeAutomaticErrorTrackingGate(enabled = true)
    private val crashCollectionConsentPort = FakeCrashCollectionConsentPort()
    private val telemetryUploadScheduler = FakeTelemetryUploadSchedulerPort()
    private val useCase =
        ObserveAutomaticErrorTrackingUseCase(gate, crashCollectionConsentPort, telemetryUploadScheduler)

    @Test
    fun `start applies the current gate state`() =
        runTest {
            // backgroundScope tasks are not driven by the test scope's
            // advanceUntilIdle(), so hand the use case a standalone
            // TestScope on the same scheduler and advance THAT scope.
            val collectionScope = TestScope(testScheduler)
            useCase.start(collectionScope)
            collectionScope.advanceUntilIdle()

            assertEquals(listOf(true), crashCollectionConsentPort.enabledCalls)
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

            assertEquals(listOf(true, false), crashCollectionConsentPort.enabledCalls)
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
                    crashCollectionConsentPort,
                    telemetryUploadScheduler,
                )

            val collectionScope = TestScope(testScheduler)
            offUseCase.start(collectionScope)
            collectionScope.advanceUntilIdle()

            assertEquals(listOf(false), crashCollectionConsentPort.enabledCalls)
            assertEquals(0, telemetryUploadScheduler.scheduleCallCount)
            assertEquals(1, telemetryUploadScheduler.cancelCallCount)
        }

    @Test
    fun `cold start resolving to true never emits pre-load false`() =
        runTest {
            val delayedGate = DelayedAutomaticErrorTrackingGate()
            val delayedUseCase =
                ObserveAutomaticErrorTrackingUseCase(
                    delayedGate,
                    crashCollectionConsentPort,
                    telemetryUploadScheduler,
                )

            val collectionScope = TestScope(testScheduler)
            delayedUseCase.start(collectionScope)
            collectionScope.advanceUntilIdle()

            assertEquals(emptyList<Boolean>(), crashCollectionConsentPort.enabledCalls)
            assertEquals(0, telemetryUploadScheduler.scheduleCallCount)
            assertEquals(0, telemetryUploadScheduler.cancelCallCount)

            delayedGate.resolve(true)
            collectionScope.advanceUntilIdle()

            assertEquals(listOf(true), crashCollectionConsentPort.enabledCalls)
            assertEquals(1, telemetryUploadScheduler.scheduleCallCount)
            assertEquals(0, telemetryUploadScheduler.cancelCallCount)
        }

    @Test
    fun `cold start resolving to false disables tracking once after load`() =
        runTest {
            val delayedGate = DelayedAutomaticErrorTrackingGate()
            val delayedUseCase =
                ObserveAutomaticErrorTrackingUseCase(
                    delayedGate,
                    crashCollectionConsentPort,
                    telemetryUploadScheduler,
                )

            val collectionScope = TestScope(testScheduler)
            delayedUseCase.start(collectionScope)
            collectionScope.advanceUntilIdle()

            assertEquals(emptyList<Boolean>(), crashCollectionConsentPort.enabledCalls)

            delayedGate.resolve(false)
            collectionScope.advanceUntilIdle()

            assertEquals(listOf(false), crashCollectionConsentPort.enabledCalls)
            assertEquals(0, telemetryUploadScheduler.scheduleCallCount)
            assertEquals(1, telemetryUploadScheduler.cancelCallCount)
        }

    @Test
    fun `cold start resolving true then toggling false disables tracking`() =
        runTest {
            val delayedGate = DelayedAutomaticErrorTrackingGate()
            val delayedUseCase =
                ObserveAutomaticErrorTrackingUseCase(
                    delayedGate,
                    crashCollectionConsentPort,
                    telemetryUploadScheduler,
                )

            val collectionScope = TestScope(testScheduler)
            delayedUseCase.start(collectionScope)
            collectionScope.advanceUntilIdle()

            delayedGate.resolve(true)
            collectionScope.advanceUntilIdle()
            delayedGate.resolve(false)
            collectionScope.advanceUntilIdle()

            assertEquals(listOf(true, false), crashCollectionConsentPort.enabledCalls)
            assertEquals(1, telemetryUploadScheduler.scheduleCallCount)
            assertEquals(1, telemetryUploadScheduler.cancelCallCount)
        }

    private class DelayedAutomaticErrorTrackingGate : AutomaticErrorTrackingGatePort {
        private val placeholderState = MutableStateFlow(false)
        private val resolvedState = MutableStateFlow<Boolean?>(null)

        override val isEnabledFlow: StateFlow<Boolean> = placeholderState.asStateFlow()
        override val resolvedEnabledFlow: Flow<Boolean> =
            resolvedState.filterNotNull().distinctUntilChanged()

        override fun isAutomaticErrorTrackingEnabled(): Boolean = placeholderState.value

        fun resolve(enabled: Boolean) {
            placeholderState.value = enabled
            resolvedState.value = enabled
        }
    }
}
