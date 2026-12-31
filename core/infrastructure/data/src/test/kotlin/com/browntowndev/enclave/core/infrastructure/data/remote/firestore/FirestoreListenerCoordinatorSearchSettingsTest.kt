package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Coverage for the vault-unlock gate on `FirestoreListenerCoordinator.startListening()`
 * with respect to the new `search_tool_settings` collection. The new handler rides
 * the existing `sync_events` live listener; we do NOT introduce a new gate. The
 * assertions look at whether the coordinator attached its sync_events listener
 * (which would subsequently route events through `FirestoreSyncEventDispatcher`
 * to entity handlers, including `SearchToolSettingsSyncHandler`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class FirestoreListenerCoordinatorSearchSettingsTest {
    @Test
    fun `S-LISTENER-001 listener does not apply search_tool_settings events while vault is locked`() =
        runTest {
            val fixture = coordinatorFixture(vaultUnlocked = false)

            fixture.coordinator.startListening()
            fixture.externalScope.advanceUntilIdle()
            advanceUntilIdle()

            // Gate contract: when the vault is locked, attachLiveListener is never
            // called. This guarantees the search_tool_settings handler (and every
            // other handler downstream of the sync_events feed) is not invoked.
            assertEquals(0, fixture.gateway.listenCalls.size)
        }

    @Test
    fun `S-LISTENER-002 listener applies search_tool_settings events once the vault is unlocked`() =
        runTest {
            val fixture = coordinatorFixture(vaultUnlocked = false)

            // First start: vault is locked → no listener attached.
            fixture.coordinator.startListening()
            fixture.externalScope.advanceUntilIdle()
            advanceUntilIdle()
            assertEquals(0, fixture.gateway.listenCalls.size)

            // Unlock the vault and try again. The second startListening() call
            // observes isDeviceKeyAvailable() == true and must attach the listener.
            fixture.cryptoManager.isDeviceKeyAvailableValue = true
            fixture.coordinator.startListening()
            fixture.externalScope.advanceUntilIdle()
            advanceUntilIdle()
            runCurrent()

            val callback = fixture.gateway.listenerCallbacks.singleOrNull()
            assertNotNull(callback, "after unlock, startListening must attach a listener")

            // Drive a synthetic live event for the search_tool_settings singleton.
            val syntheticEvent = coordinatorSyncEvent(1L, entityId = "main")
            callback?.invoke(listOf(syntheticEvent))
            fixture.externalScope.advanceUntilIdle()
            advanceUntilIdle()

            // The event must have been dispatched to the applier exactly once.
            assertEquals(listOf("test-user-id" to syntheticEvent), fixture.dispatcher.applyCalls)
        }
}
