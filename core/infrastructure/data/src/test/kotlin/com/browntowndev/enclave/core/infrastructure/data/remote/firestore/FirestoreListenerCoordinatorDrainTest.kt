package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Characterization tests for the contiguous-sequence drain in
 * [FirestoreListenerCoordinator] (ENC-922). These pin the observable
 * behaviour of both walks that share the pending buffer — the peek-only
 * prefetch collection in `applyLiveEvents` and the remove-and-apply drain —
 * before they are unified into one algorithm: in-order application, gap
 * handling, duplicates, out-of-order arrival, empty deliveries, and the
 * apply-failure requeue path.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class FirestoreListenerCoordinatorDrainTest {
    @Test
    fun inOrderEventsArePrefetchedAndAppliedInSequenceAndAdvanceCursor() =
        runTest {
            val fixture = buildFixture()
            fixture.deliver(listOf(event(1L), event(2L), event(3L)))

            assertEquals(listOf(1L, 2L, 3L), fixture.prefetchedSequences.single())
            assertEquals(listOf(1L, 2L, 3L), fixture.appliedSequences)
            assertEquals(3L, fixture.stateStore.lastAppliedSequence(USER_ID))
        }

    @Test
    fun gapStopsPrefetchAndDrainAndFillingTheGapDrainsTheBufferedRemainder() =
        runTest {
            val fixture = buildFixture()

            fixture.deliver(listOf(event(1L), event(3L)))
            assertEquals(listOf(1L), fixture.prefetchedSequences.single())
            assertEquals(listOf(1L), fixture.appliedSequences)
            assertEquals(1L, fixture.stateStore.lastAppliedSequence(USER_ID))

            fixture.deliver(listOf(event(2L)))
            assertEquals(listOf(2L, 3L), fixture.prefetchedSequences.last())
            assertEquals(listOf(1L, 2L, 3L), fixture.appliedSequences)
            assertEquals(3L, fixture.stateStore.lastAppliedSequence(USER_ID))
        }

    @Test
    fun duplicateSequencesWithinOneBatchApplyOnceWithTheLastBufferedEvent() =
        runTest {
            val fixture = buildFixture()

            fixture.deliver(listOf(event(1L, entityId = "first-copy"), event(1L, entityId = "last-copy"), event(2L)))
            assertEquals(listOf(1L, 2L), fixture.prefetchedSequences.single())
            assertEquals(listOf("last-copy", "e2"), fixture.appliedEntityIds)
            assertEquals(2L, fixture.stateStore.lastAppliedSequence(USER_ID))

            // A redelivery at or below the applied cursor is dropped entirely:
            // neither prefetched nor applied again.
            val prefetchCountBefore = fixture.cache.prefetchCalls.size
            fixture.deliver(listOf(event(1L, entityId = "stale-copy"), event(2L, entityId = "stale-copy-2")))
            assertEquals(prefetchCountBefore, fixture.cache.prefetchCalls.size)
            assertEquals(listOf("last-copy", "e2"), fixture.appliedEntityIds)
            assertEquals(2L, fixture.stateStore.lastAppliedSequence(USER_ID))
        }

    @Test
    fun outOfOrderArrivalIsAppliedInSequenceOrder() =
        runTest {
            val fixture = buildFixture()

            fixture.deliver(listOf(event(3L), event(1L), event(2L)))

            assertEquals(listOf(1L, 2L, 3L), fixture.prefetchedSequences.single())
            assertEquals(listOf(1L, 2L, 3L), fixture.appliedSequences)
            assertEquals(3L, fixture.stateStore.lastAppliedSequence(USER_ID))
        }

    @Test
    fun emptyDeliveryPrefetchesAndAppliesNothing() =
        runTest {
            val fixture = buildFixture()

            fixture.deliver(emptyList())

            assertEquals(0, fixture.cache.prefetchCalls.size)
            assertEquals(emptyList<Long>(), fixture.appliedSequences)
            assertEquals(0L, fixture.stateStore.lastAppliedSequence(USER_ID))
            assertEquals(1, fixture.cache.clearCalls)
        }

    @Test
    fun failedApplyRequeuesTheEventStopsTheDrainAndRetriesOnTheNextDelivery() =
        runTest {
            val fixture = buildFixture()
            fixture.dispatcher.applyThrowable = IllegalStateException("apply boom")

            fixture.deliver(listOf(event(1L), event(2L)))
            // Prefetch peeks the whole contiguous run before the drain starts...
            assertEquals(listOf(1L, 2L), fixture.prefetchedSequences.single())
            // ...but the drain stops at the first failure, leaving the cursor put.
            assertEquals(listOf(1L), fixture.appliedSequences)
            assertEquals(0L, fixture.stateStore.lastAppliedSequence(USER_ID))

            fixture.dispatcher.applyThrowable = null
            fixture.deliver(emptyList())
            assertEquals(listOf(1L, 2L), fixture.prefetchedSequences.last())
            assertEquals(listOf(1L, 1L, 2L), fixture.appliedSequences)
            assertEquals(2L, fixture.stateStore.lastAppliedSequence(USER_ID))
        }

    private fun event(
        sequence: Long,
        entityId: String = "e$sequence",
    ): FirestoreSyncEvent =
        FirestoreSyncEvent(
            sequence = sequence,
            schemaVersion = 1,
            operation = "upsert",
            collectionPath = "search_tool_settings",
            entityType = "search_tool_settings",
            entityId = entityId,
            entityPath = "users/$USER_ID/search_tool_settings/$entityId",
            sourceExists = true,
            sourceUpdatedAt = 1700000000000L,
            sourceDeleted = false,
            deviceId = "device-1",
            clientMutationId = "mut-$sequence",
            triggerEventId = "evt-$sequence",
            emittedAtMillis = 1700000000000L,
        )

    private fun kotlinx.coroutines.test.TestScope.buildFixture(): Fixture {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val externalScope = TestScope(testDispatcher)
        val cryptoManager = FakeCryptoManagerPort()
        cryptoManager.hasCachedKeyValue = true
        val gateway = FakeFeedQueryGateway()
        val feedClient = FirestoreSyncEventFeedClient(gateway = gateway)
        val dispatcher = RecordingSyncEventDispatcher()
        val stateStore = FirestoreSyncStateStore()
        val cache = RecordingDocumentCache(fakeFirestore())
        val coordinator =
            FirestoreListenerCoordinator(
                ctx =
                    testSyncContext(
                        cryptoManager = cryptoManager,
                        userId = USER_ID,
                    ),
                syncEventFeedClient = feedClient,
                syncEventApplier = dispatcher,
                syncStateStore = stateStore,
                externalScope = externalScope,
                cache = cache,
            )

        coordinator.startListening()
        externalScope.advanceUntilIdle()
        advanceUntilIdle()

        return Fixture(
            callback = checkNotNull(gateway.listenerCallbacks.singleOrNull()),
            dispatcher = dispatcher,
            stateStore = stateStore,
            cache = cache,
        )
    }

    private class Fixture(
        private val callback: suspend (List<FirestoreSyncEvent>) -> Unit,
        val dispatcher: RecordingSyncEventDispatcher,
        val stateStore: FirestoreSyncStateStore,
        val cache: RecordingDocumentCache,
    ) {
        suspend fun deliver(events: List<FirestoreSyncEvent>) = callback(events)

        val appliedSequences: List<Long> get() = dispatcher.applyCalls.map { it.second.sequence }

        val appliedEntityIds: List<String> get() = dispatcher.applyCalls.map { it.second.entityId }

        val prefetchedSequences: List<List<Long>>
            get() = cache.prefetchCalls.map { (_, events) -> events.map { it.sequence } }
    }

    private companion object {
        const val USER_ID = "test-user-id"
    }
}
