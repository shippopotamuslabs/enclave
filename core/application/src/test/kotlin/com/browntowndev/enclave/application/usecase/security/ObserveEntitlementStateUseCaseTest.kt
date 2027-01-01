package com.browntowndev.enclave.application.usecase.security

import app.cash.turbine.test
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ObserveEntitlementStateUseCaseTest {
    @Test
    fun `invoke passes through entitlement state updates`() =
        runTest {
            val fake = FakeEntitlementPort(EntitlementState.Checking)
            val useCase = ObserveEntitlementStateUseCase(fake)

            useCase().test {
                assertEquals(EntitlementState.Checking, awaitItem())

                fake.setEntitlementState(EntitlementState.Entitled())
                assertEquals(EntitlementState.Entitled(), awaitItem())

                fake.setEntitlementState(EntitlementState.NotEntitled)
                assertEquals(EntitlementState.NotEntitled, awaitItem())

                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `firstSettled returns the current settled value immediately`() =
        runTest {
            val useCase = ObserveEntitlementStateUseCase(FakeEntitlementPort(EntitlementState.Entitled()))

            assertEquals(EntitlementState.Entitled(), useCase.firstSettled())
        }

    @Test
    fun `firstSettled suspends through Checking until a verdict lands`() =
        runTest {
            val fake = FakeEntitlementPort(EntitlementState.Checking)
            val useCase = ObserveEntitlementStateUseCase(fake)

            val deferred = async { useCase.firstSettled() }
            runCurrent()
            assertFalse(deferred.isCompleted)

            fake.setEntitlementState(EntitlementState.NotEntitled)

            assertEquals(EntitlementState.NotEntitled, deferred.await())
        }
}
