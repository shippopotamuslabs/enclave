package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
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
            val fixture = startedCoordinatorFixture()
            fixture.deliver(listOf(coordinatorSyncEvent(1L), coordinatorSyncEvent(2L), coordinatorSyncEvent(3L)))

            assertEquals(listOf(1L, 2L, 3L), fixture.prefetchedSequences.single())
            assertEquals(listOf(1L, 2L, 3L), fixture.appliedSequences)
            assertEquals(3L, fixture.stateStore.lastAppliedSequence(COORDINATOR_TEST_USER_ID))
        }

    @Test
    fun gapStopsPrefetchAndDrainAndFillingTheGapDrainsTheBufferedRemainder() =
        runTest {
            val fixture = startedCoordinatorFixture()

            fixture.deliver(listOf(coordinatorSyncEvent(1L), coordinatorSyncEvent(3L)))
            assertEquals(listOf(1L), fixture.prefetchedSequences.single())
            assertEquals(listOf(1L), fixture.appliedSequences)
            assertEquals(1L, fixture.stateStore.lastAppliedSequence(COORDINATOR_TEST_USER_ID))

            fixture.deliver(listOf(coordinatorSyncEvent(2L)))
            assertEquals(listOf(2L, 3L), fixture.prefetchedSequences.last())
            assertEquals(listOf(1L, 2L, 3L), fixture.appliedSequences)
            assertEquals(3L, fixture.stateStore.lastAppliedSequence(COORDINATOR_TEST_USER_ID))
        }

    @Test
    fun duplicateSequencesWithinOneBatchApplyOnceWithTheLastBufferedEvent() =
        runTest {
            val fixture = startedCoordinatorFixture()

            fixture.deliver(
                listOf(
                    coordinatorSyncEvent(1L, entityId = "first-copy"),
                    coordinatorSyncEvent(1L, entityId = "last-copy"),
                    coordinatorSyncEvent(2L),
                ),
            )
            assertEquals(listOf(1L, 2L), fixture.prefetchedSequences.single())
            assertEquals(listOf("last-copy", "e2"), fixture.appliedEntityIds)
            assertEquals(2L, fixture.stateStore.lastAppliedSequence(COORDINATOR_TEST_USER_ID))

            // A redelivery at or below the applied cursor is dropped entirely:
            // neither prefetched nor applied again.
            val prefetchCountBefore = fixture.cache.prefetchCalls.size
            fixture.deliver(
                listOf(
                    coordinatorSyncEvent(1L, entityId = "stale-copy"),
                    coordinatorSyncEvent(2L, entityId = "stale-copy-2"),
                ),
            )
            assertEquals(prefetchCountBefore, fixture.cache.prefetchCalls.size)
            assertEquals(listOf("last-copy", "e2"), fixture.appliedEntityIds)
            assertEquals(2L, fixture.stateStore.lastAppliedSequence(COORDINATOR_TEST_USER_ID))
        }

    @Test
    fun outOfOrderArrivalIsAppliedInSequenceOrder() =
        runTest {
            val fixture = startedCoordinatorFixture()

            fixture.deliver(listOf(coordinatorSyncEvent(3L), coordinatorSyncEvent(1L), coordinatorSyncEvent(2L)))

            assertEquals(listOf(1L, 2L, 3L), fixture.prefetchedSequences.single())
            assertEquals(listOf(1L, 2L, 3L), fixture.appliedSequences)
            assertEquals(3L, fixture.stateStore.lastAppliedSequence(COORDINATOR_TEST_USER_ID))
        }

    @Test
    fun emptyDeliveryPrefetchesAndAppliesNothing() =
        runTest {
            val fixture = startedCoordinatorFixture()

            fixture.deliver(emptyList())

            assertEquals(0, fixture.cache.prefetchCalls.size)
            assertEquals(emptyList<Long>(), fixture.appliedSequences)
            assertEquals(0L, fixture.stateStore.lastAppliedSequence(COORDINATOR_TEST_USER_ID))
            assertEquals(1, fixture.cache.clearCalls)
        }

    @Test
    fun failedApplyRequeuesTheEventStopsTheDrainAndRetriesOnTheNextDelivery() =
        runTest {
            val fixture = startedCoordinatorFixture()
            fixture.dispatcher.applyThrowable = IllegalStateException("apply boom")

            fixture.deliver(listOf(coordinatorSyncEvent(1L), coordinatorSyncEvent(2L)))
            // Prefetch peeks the whole contiguous run before the drain starts...
            assertEquals(listOf(1L, 2L), fixture.prefetchedSequences.single())
            // ...but the drain stops at the first failure, leaving the cursor put.
            assertEquals(listOf(1L), fixture.appliedSequences)
            assertEquals(0L, fixture.stateStore.lastAppliedSequence(COORDINATOR_TEST_USER_ID))

            fixture.dispatcher.applyThrowable = null
            fixture.deliver(emptyList())
            assertEquals(listOf(1L, 2L), fixture.prefetchedSequences.last())
            assertEquals(listOf(1L, 1L, 2L), fixture.appliedSequences)
            assertEquals(2L, fixture.stateStore.lastAppliedSequence(COORDINATOR_TEST_USER_ID))
        }

    @Test
    fun failedApplyEmitsOneExpectedListenerOutcomeWithBoundedCollection() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val fixture = startedCoordinatorFixture(telemetryEventPort)
            fixture.dispatcher.applyThrowable = IllegalStateException("apply boom")

            fixture.deliver(listOf(coordinatorSyncEvent(1L).copy(collectionPath = "messages")))

            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(OPERATION_SYNC_LISTENER, outcome.operationName)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.UNKNOWN, outcome.errorType)
            assertEquals("sync_events_apply_failed;collection=messages", outcome.errorMessage)
        }

    @Test
    fun failedApplyWithUnknownCollectionEmitsBoundedUnknownCollection() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val fixture = startedCoordinatorFixture(telemetryEventPort)
            fixture.dispatcher.applyThrowable = IllegalStateException("apply boom")

            fixture.deliver(listOf(coordinatorSyncEvent(1L).copy(collectionPath = "bogus_collection")))

            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(OPERATION_SYNC_LISTENER, outcome.operationName)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.UNKNOWN, outcome.errorType)
            assertEquals("sync_events_apply_failed;collection=unknown", outcome.errorMessage)
        }

    @Test
    fun cancellingApplyEmitsNoListenerOutcome() =
        runTest {
            val telemetryEventPort = FakeTelemetryEventPort()
            val fixture = startedCoordinatorFixture(telemetryEventPort)
            fixture.dispatcher.applyThrowable = CancellationException("cancelled")

            assertThrows<CancellationException> {
                fixture.deliver(listOf(coordinatorSyncEvent(1L)))
            }
            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
        }
}
