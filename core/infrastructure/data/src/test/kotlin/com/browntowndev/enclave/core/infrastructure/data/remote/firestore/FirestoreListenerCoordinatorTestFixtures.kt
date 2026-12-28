package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle

/** User id shared by the `FirestoreListenerCoordinator` tests in this package. */
internal const val COORDINATOR_TEST_USER_ID: String = "test-user-id"

/** Builds a `search_tool_settings` sync event with the fields the coordinator tests rely on. */
internal fun coordinatorSyncEvent(
    sequence: Long,
    entityId: String = "e$sequence",
    userId: String = COORDINATOR_TEST_USER_ID,
): FirestoreSyncEvent =
    FirestoreSyncEvent(
        sequence = sequence,
        schemaVersion = 1,
        operation = "upsert",
        collectionPath = "search_tool_settings",
        entityType = "search_tool_settings",
        entityId = entityId,
        entityPath = "users/$userId/search_tool_settings/$entityId",
        sourceExists = true,
        sourceUpdatedAt = 1700000000000L,
        sourceDeleted = false,
        deviceId = "device-1",
        clientMutationId = "mut-$sequence",
        triggerEventId = "evt-$sequence",
        emittedAtMillis = 1700000000000L,
    )

/**
 * A [FirestoreListenerCoordinator] wired over the shared recording fakes:
 * unlocked (by default) [FakeCryptoManagerPort], [FakeFeedQueryGateway]-backed
 * feed client, [RecordingSyncEventDispatcher], and in-memory
 * [FirestoreSyncStateStore]. The coordinator is not started; callers drive
 * [FirestoreListenerCoordinator.startListening] /
 * [FirestoreListenerCoordinator.stopListening] themselves, advancing
 * [externalScope] as needed. [cache] is always available for assertions but
 * only passed to the coordinator when the fixture is built `withCache`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FirestoreListenerCoordinatorFixture(
    val coordinator: FirestoreListenerCoordinator,
    val gateway: FakeFeedQueryGateway,
    val cryptoManager: FakeCryptoManagerPort,
    val dispatcher: RecordingSyncEventDispatcher,
    val stateStore: FirestoreSyncStateStore,
    val cache: RecordingDocumentCache,
    val externalScope: TestScope,
) {
    suspend fun deliver(events: List<FirestoreSyncEvent>) {
        checkNotNull(gateway.listenerCallbacks.singleOrNull()).invoke(events)
    }

    val appliedSequences: List<Long> get() = dispatcher.applyCalls.map { it.second.sequence }

    val appliedEntityIds: List<String> get() = dispatcher.applyCalls.map { it.second.entityId }

    val prefetchedSequences: List<List<Long>>
        get() = cache.prefetchCalls.map { (_, events) -> events.map { it.sequence } }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.coordinatorFixture(
    vaultUnlocked: Boolean = true,
    withCache: Boolean = false,
    telemetryEventPort: FakeTelemetryEventPort? = null,
): FirestoreListenerCoordinatorFixture {
    val testDispatcher = StandardTestDispatcher(testScheduler)
    val externalScope = TestScope(testDispatcher)
    val cryptoManager = FakeCryptoManagerPort()
    cryptoManager.hasCachedKeyValue = vaultUnlocked
    val gateway = FakeFeedQueryGateway()
    val dispatcher = RecordingSyncEventDispatcher()
    val stateStore = FirestoreSyncStateStore()
    val cache = RecordingDocumentCache(fakeFirestore())
    val coordinator =
        FirestoreListenerCoordinator(
            ctx =
                testSyncContext(
                    cryptoManager = cryptoManager,
                    emitter =
                        SyncExpectedFailureEmitter(
                            EmitOperationOutcomeUseCase(telemetryEventPort ?: FakeTelemetryEventPort()),
                            FakeLoggingPort(),
                            SystemClock(),
                            CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                        ),
                    userId = COORDINATOR_TEST_USER_ID,
                ),
            syncEventFeedClient = FirestoreSyncEventFeedClient(gateway = gateway),
            syncEventApplier = dispatcher,
            syncStateStore = stateStore,
            externalScope = externalScope,
            cache = if (withCache) cache else null,
        )
    return FirestoreListenerCoordinatorFixture(
        coordinator = coordinator,
        gateway = gateway,
        cryptoManager = cryptoManager,
        dispatcher = dispatcher,
        stateStore = stateStore,
        cache = cache,
        externalScope = externalScope,
    )
}

/** A [coordinatorFixture] with the document cache attached and listening already started. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.startedCoordinatorFixture(telemetryEventPort: FakeTelemetryEventPort? = null): FirestoreListenerCoordinatorFixture {
    val fixture = coordinatorFixture(withCache = true, telemetryEventPort = telemetryEventPort)
    fixture.coordinator.startListening()
    fixture.externalScope.advanceUntilIdle()
    advanceUntilIdle()
    return fixture
}
