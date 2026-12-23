package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Listener lifecycle contract: a stale [FirestoreListenerCoordinator.stopListening] coroutine
 * must not detach a listener attached by a newer [FirestoreListenerCoordinator.startListening].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class FirestoreListenerCoordinatorLifecycleTest {
    @Test
    fun staleStopDoesNotDetachNewerStart() =
        runTest {
            val fixture = coordinatorFixture()

            fixture.coordinator.stopListening()
            fixture.coordinator.startListening()
            fixture.externalScope.advanceUntilIdle()
            advanceUntilIdle()
            runCurrent()

            assertEquals(1, fixture.gateway.listenCalls.size)
            assertEquals(
                0,
                fixture.gateway.registrations
                    .single()
                    .removeCount,
            )
        }

    @Test
    fun staleStartDoesNotAttachAfterNewerStop() =
        runTest {
            val fixture = coordinatorFixture()

            fixture.coordinator.startListening()
            fixture.coordinator.stopListening()
            fixture.externalScope.advanceUntilIdle()
            advanceUntilIdle()
            runCurrent()

            assertEquals(0, fixture.gateway.listenCalls.size)
            assertEquals(0, fixture.gateway.registrations.sumOf { it.removeCount })
        }

    @Test
    fun detachAllListenersForceDetachesRegardlessOfPendingOperations() =
        runTest {
            val fixture = coordinatorFixture()

            fixture.coordinator.startListening()
            fixture.externalScope.advanceUntilIdle()
            advanceUntilIdle()
            runCurrent()

            fixture.coordinator.detachAllListeners()
            advanceUntilIdle()

            assertEquals(
                1,
                fixture.gateway.registrations
                    .single()
                    .removeCount,
            )
        }
}
