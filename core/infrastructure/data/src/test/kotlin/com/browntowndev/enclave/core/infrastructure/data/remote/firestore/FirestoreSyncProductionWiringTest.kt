@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (FirebaseFirestore / DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.application.port.content.UserContentTarget
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.FIRESTORE_ENVELOPE_FORMAT_FIELD
import com.browntowndev.enclave.core.infrastructure.data.remote.FIRESTORE_ENVELOPE_FORMAT_V2
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRepairer
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.serverFieldHashKey
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers.ApiKeySyncHandler
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers.UtilityModelSyncHandler
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveBoundaryException
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

class FirestoreSyncProductionWiringTest {
    private lateinit var database: EnclaveDatabase

    @BeforeEach
    fun setup() {
        // Fully-qualified core.data fake: its withTransaction executes the block
        // and its DAO getters return shared fakes (the same-package legacy
        // FakeEnclaveDatabase throws on open and returns fresh DAOs per getter).
        database =
            com.browntowndev.enclave.core.infrastructure.data
                .FakeEnclaveDatabase()
    }

    @Test
    fun `unexpected null handler decode returns DecodeFailed from localStore without logging`() =
        runTest {
            val adapter = FakeSyncAdapter<ChatEntity>(collectionPath = "chats", fromFirestoreResult = null)
            val snapshot = mockk<DocumentSnapshot>()
            every { snapshot.exists() } returns true
            every { snapshot.data } returns mapOf("name" to "cipher")
            every { snapshot.getString("_sync_device_id") } returns null

            val docRef = mockk<DocumentReference>()
            val firestore = mockk<FirebaseFirestore>()
            every { firestore.document("users/alice/chats/chat-bad") } returns docRef
            every { docRef.get() } returns Tasks.forResult(snapshot)

            val localStore =
                RoomFirestoreSyncLocalStore(
                    database = database,
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    adapterLookup = mapOf("chats" to adapter),
                    repairer = FakeFirestoreSensitiveFieldRepairer(),
                    embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
                    syncStateStore = TrackingSyncStateStore(initialSequence = 4),
                    pendingSyncLookup = FirestoreSyncPendingSyncLookup(database),
                )

            withRecordingDebugLog { logging ->
                val outcome =
                    localStore.upsert(
                        collectionPath = "chats",
                        entityId = "chat-bad",
                        data = mapOf("name" to "cipher"),
                        eventDeviceId = null,
                    )

                assertTrue(outcome is UpsertLocalOutcome.DecodeFailed, "was $outcome")
                assertTrue(
                    (outcome as UpsertLocalOutcome.DecodeFailed).reason.contains("chats/chat-bad"),
                    "was ${outcome.reason}",
                )
                assertEquals(0, logging.warningCalls.size)
            }
        }

    @Test
    fun `v2 server-envelope doc hydrates via decryptBatch and lands Room-encrypted without write-back`() =
        runTest {
            val port = FakeUserContentPort()
            port.plaintextByTarget[UserContentTarget("chats", "chat-1", "name")] = "My Chat"
            val repairer =
                FirestoreSensitiveFieldRepairer(
                    StaticSensitiveFieldCatalog(),
                    SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService()),
                    port,
                )
            var decodedName: String? = null
            var upserted: String? = null
            val adapter =
                object : EntitySyncAdapter<String> {
                    override val collectionPath: String = "chats"

                    override suspend fun claimPending() = Unit

                    override suspend fun getClaimedForSync(): List<String> = emptyList()

                    override suspend fun markSynced(entities: List<String>) = Unit

                    override suspend fun toFirestore(local: String): Map<String, Any?> = emptyMap()

                    override fun fromFirestore(doc: DocumentSnapshot): String? {
                        decodedName = doc.getString("name")
                        return doc.id
                    }

                    override suspend fun upsertLocal(
                        entity: String,
                        doc: DocumentSnapshot,
                        overwrite: Boolean,
                    ): UpsertLocalOutcome {
                        upserted = entity
                        return UpsertLocalOutcome.Applied
                    }

                    override suspend fun deleteLocal(id: String) = Unit

                    override fun getEntityId(entity: String): String = entity
                }
            val snapshot = mockk<DocumentSnapshot>()
            every { snapshot.exists() } returns true
            every { snapshot.data } returns
                mapOf<String, Any?>(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    serverFieldHashKey("name") to "hash-1",
                    "created_at" to 5L,
                )
            val docRef = mockk<DocumentReference>(relaxed = true)
            every { docRef.get() } returns Tasks.forResult(snapshot)
            val firestore = mockk<FirebaseFirestore>()
            every { firestore.document("users/alice/chats/chat-1") } returns docRef
            val localStore =
                RoomFirestoreSyncLocalStore(
                    database = database,
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    adapterLookup = mapOf("chats" to adapter),
                    repairer = repairer,
                    embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
                    syncStateStore = TrackingSyncStateStore(initialSequence = 4),
                    pendingSyncLookup = FirestoreSyncPendingSyncLookup(database),
                )

            val outcome =
                localStore.upsert(
                    collectionPath = "chats",
                    entityId = "chat-1",
                    data = emptyMap(),
                    eventDeviceId = "device-b",
                )

            assertTrue(outcome is UpsertLocalOutcome.Applied, "was $outcome")
            assertEquals("PCENC:v1:aes-gcm:My Chat", decodedName)
            assertEquals("chat-1", upserted)
            verify(exactly = 0) { docRef.set(any<Map<String, Any>>(), any<SetOptions>()) }
        }

    // ENC-1389: a markerless v1 doc fails closed permanently at apply:
    // the sequence advances past it with one bounded outcome and no Room
    // overwrite (the startup rewrite converts such docs in place).
    @Test
    fun `legacy v1 doc apply fails closed permanently and advances the sequence`() =
        runTest {
            val repairer =
                FirestoreSensitiveFieldRepairer(
                    StaticSensitiveFieldCatalog(),
                    SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService()),
                    FakeUserContentPort(),
                )
            var upsertCalls = 0
            val adapter =
                object : EntitySyncAdapter<String> {
                    override val collectionPath: String = "chats"

                    override suspend fun claimPending() = Unit

                    override suspend fun getClaimedForSync(): List<String> = emptyList()

                    override suspend fun markSynced(entities: List<String>) = Unit

                    override suspend fun toFirestore(local: String): Map<String, Any?> = emptyMap()

                    override fun fromFirestore(doc: DocumentSnapshot): String? = doc.id

                    override suspend fun upsertLocal(
                        entity: String,
                        doc: DocumentSnapshot,
                        overwrite: Boolean,
                    ): UpsertLocalOutcome {
                        upsertCalls += 1
                        return UpsertLocalOutcome.Applied
                    }

                    override suspend fun deleteLocal(id: String) = Unit

                    override fun getEntityId(entity: String): String = entity
                }
            val legacyData = mapOf<String, Any?>("name" to "PCENC:v1:aes-gcm:Secret")
            val snapshot = mockk<DocumentSnapshot>()
            every { snapshot.exists() } returns true
            every { snapshot.data } returns legacyData
            val docRef = mockk<DocumentReference>(relaxed = true)
            every { docRef.get() } returns Tasks.forResult(snapshot)
            val firestore = mockk<FirebaseFirestore>()
            every { firestore.document("users/alice/chats/chat-legacy") } returns docRef
            val stateStore = TrackingSyncStateStore(initialSequence = 4)
            val localStore =
                RoomFirestoreSyncLocalStore(
                    database = database,
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    adapterLookup = mapOf("chats" to adapter),
                    repairer = repairer,
                    embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
                    syncStateStore = stateStore,
                    pendingSyncLookup = FirestoreSyncPendingSyncLookup(database),
                )
            val telemetry = FakeTelemetry()
            val applier =
                FirestoreSyncEventApplier(
                    sourceDocuments =
                        object : FirestoreSyncSourceDocumentStore {
                            override suspend fun getDocument(path: String): Map<String, Any?>? = legacyData
                        },
                    localStore = localStore,
                    stateStore = stateStore,
                    telemetry = telemetry,
                )
            val event =
                FirestoreSyncEvent(
                    sequence = 5,
                    schemaVersion = 1,
                    operation = "upsert",
                    collectionPath = "chats",
                    entityType = "chats",
                    entityId = "chat-legacy",
                    entityPath = "users/alice/chats/chat-legacy",
                    sourceExists = true,
                    sourceUpdatedAt = 1700000001000L,
                    sourceDeleted = false,
                    deviceId = null,
                    clientMutationId = null,
                    triggerEventId = "event-5",
                    emittedAtMillis = 1700000001001L,
                )

            val result = applier.apply(userId = "alice", event = event)

            assertEquals(5L, result.lastAppliedSequence)
            assertEquals(5L, stateStore.sequence)
            assertEquals(0, upsertCalls)
            val outcomes = telemetry.emittedOperationOutcomes.filter { it.operationName.value == OPERATION_SENSITIVE_HYDRATION }
            assertEquals(1, outcomes.size)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcomes.single().errorType)
        }

    @Test
    fun `v2 hydration failure rejects the doc fail-closed without applying sensitive fields`() {
            val repairer =
                FirestoreSensitiveFieldRepairer(
                    StaticSensitiveFieldCatalog(),
                    SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService()),
                    FakeUserContentPort(),
                )
            var upsertCalls = 0
            val adapter =
                object : EntitySyncAdapter<String> {
                    override val collectionPath: String = "chats"

                    override suspend fun claimPending() = Unit

                    override suspend fun getClaimedForSync(): List<String> = emptyList()

                    override suspend fun markSynced(entities: List<String>) = Unit

                    override suspend fun toFirestore(local: String): Map<String, Any?> = emptyMap()

                    override fun fromFirestore(doc: DocumentSnapshot): String? = doc.id

                    override suspend fun upsertLocal(
                        entity: String,
                        doc: DocumentSnapshot,
                        overwrite: Boolean,
                    ): UpsertLocalOutcome {
                        upsertCalls += 1
                        return UpsertLocalOutcome.Applied
                    }

                    override suspend fun deleteLocal(id: String) = Unit

                    override fun getEntityId(entity: String): String = entity
                }
            val snapshot = mockk<DocumentSnapshot>()
            every { snapshot.exists() } returns true
            every { snapshot.data } returns
                mapOf<String, Any?>(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    serverFieldHashKey("name") to "hash-1",
                )
            val docRef = mockk<DocumentReference>(relaxed = true)
            every { docRef.get() } returns Tasks.forResult(snapshot)
            val firestore = mockk<FirebaseFirestore>()
            every { firestore.document("users/alice/chats/chat-1") } returns docRef
            val localStore =
                RoomFirestoreSyncLocalStore(
                    database = database,
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    adapterLookup = mapOf("chats" to adapter),
                    repairer = repairer,
                    embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
                    syncStateStore = TrackingSyncStateStore(initialSequence = 4),
                    pendingSyncLookup = FirestoreSyncPendingSyncLookup(database),
                )

            assertThrows(SensitiveBoundaryException::class.java) {
                kotlinx.coroutines.runBlocking {
                    localStore.upsert(
                        collectionPath = "chats",
                        entityId = "chat-1",
                        data = emptyMap(),
                        eventDeviceId = "device-b",
                    )
                }
            }
            assertEquals(0, upsertCalls)
        }

    @Test
    fun `unexpected null handler decode records one exceptional failure and advances sequence`() =
        runTest {
            val stateStore = TrackingSyncStateStore(initialSequence = 4)
            val telemetry = FakeTelemetry()
            val adapter = FakeSyncAdapter<ChatEntity>(collectionPath = "chats", fromFirestoreResult = null)
            val snapshot = mockk<DocumentSnapshot>()
            every { snapshot.exists() } returns true
            every { snapshot.data } returns mapOf("name" to "cipher")
            every { snapshot.getString("_sync_device_id") } returns null

            val docRef = mockk<DocumentReference>()
            val firestore = mockk<FirebaseFirestore>()
            every { firestore.document("users/alice/chats/chat-bad") } returns docRef
            every { docRef.get() } returns Tasks.forResult(snapshot)

            val localStore =
                RoomFirestoreSyncLocalStore(
                    database = database,
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    adapterLookup = mapOf("chats" to adapter),
                    repairer = FakeFirestoreSensitiveFieldRepairer(),
                    embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
                    syncStateStore = stateStore,
                    pendingSyncLookup = FirestoreSyncPendingSyncLookup(database),
                )
            val applier =
                FirestoreSyncEventApplier(
                    sourceDocuments =
                        object : FirestoreSyncSourceDocumentStore {
                            override suspend fun getDocument(path: String): Map<String, Any?>? = mapOf("name" to "cipher")
                        },
                    localStore = localStore,
                    stateStore = stateStore,
                    telemetry = telemetry,
                )

            withRecordingDebugLog { logging ->
                val result =
                    applier.apply(
                        userId = "alice",
                        event =
                            FirestoreSyncEvent(
                                sequence = 5,
                                schemaVersion = 1,
                                operation = "upsert",
                                collectionPath = "chats",
                                entityType = "chats",
                                entityId = "chat-bad",
                                entityPath = "users/alice/chats/chat-bad",
                                sourceExists = true,
                                sourceUpdatedAt = 1700000001000L,
                                sourceDeleted = false,
                                deviceId = null,
                                clientMutationId = null,
                                triggerEventId = "event-5",
                                emittedAtMillis = 1700000001001L,
                            ),
                    )

                assertEquals(0, result.appliedCount)
                assertEquals(5L, result.lastAppliedSequence)
                assertEquals(5L, stateStore.sequence)
                assertEquals(1, telemetry.emittedEvents.size)
                val outcome = telemetry.emittedEvents.single() as OperationOutcome
                assertEquals(OperationName("sync.upsert.decode"), outcome.operationName)
                assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
                assertEquals(true, outcome.isTerminal)
                assertTrue(logging.warningCalls.any { (_, msg) -> msg.contains("chats/chat-bad") })
            }
        }

    @Test
    fun `retired utility_model doc skips as warning without exceptional failure and completes later collections`() =
        runTest {
            val syncContext = testSyncContext(daos = testFirestoreSyncDaos())
            val utilityHandler = UtilityModelSyncHandler(syncContext)
            val mediaEntity =
                LibraryItemEntity(
                    id = "m-1",
                    title = "p",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = "u",
                    prompt = "p",
                    mediaType = "IMAGE",
                )
            val mediaAdapter = FakeSyncAdapter<LibraryItemEntity>(collectionPath = "studio_gallery", fromFirestoreResult = mediaEntity)

            val deadDoc = mockk<DocumentSnapshot>(relaxed = true)
            every { deadDoc.id } returns "dead-classifier"
            every { deadDoc.exists() } returns true
            every { deadDoc.data } returns mapOf("utility_type" to "image_safety_classifier")
            every { deadDoc.getString("utility_type") } returns "image_safety_classifier"
            every { deadDoc.getString("_sync_device_id") } returns null

            val liveDoc = mockk<DocumentSnapshot>(relaxed = true)
            every { liveDoc.id } returns "m-1"
            every { liveDoc.exists() } returns true
            every { liveDoc.data } returns mapOf("media_type" to "IMAGE")
            every { liveDoc.getString("_sync_device_id") } returns null

            val deadDocRef = mockk<DocumentReference>()
            every { deadDocRef.get() } returns Tasks.forResult(deadDoc)
            val liveDocRef = mockk<DocumentReference>()
            every { liveDocRef.get() } returns Tasks.forResult(liveDoc)

            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            every { firestore.collection("users/alice/utility_models") } returns
                firestoreCollectionOf(firestoreQuerySnapshotOf(listOf(deadDoc)))
            every { firestore.collection("users/alice/studio_gallery") } returns
                firestoreCollectionOf(firestoreQuerySnapshotOf(listOf(liveDoc)))
            every { firestore.document("users/alice/utility_models/dead-classifier") } returns deadDocRef
            every { firestore.document("users/alice/studio_gallery/m-1") } returns liveDocRef

            val adapters =
                mapOf(
                    "utility_models" to utilityHandler,
                    "studio_gallery" to mediaAdapter,
                )
            val localStore =
                RoomFirestoreSyncLocalStore(
                    database = database,
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    adapterLookup = adapters,
                    repairer = FakeFirestoreSensitiveFieldRepairer(),
                    embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
                    syncStateStore = TrackingSyncStateStore(initialSequence = 0),
                    pendingSyncLookup = FirestoreSyncPendingSyncLookup(database),
                )
            val reconciler =
                FirestoreSyncEntityReconciler(
                    firestore = firestore,
                    ctx = syncContext,
                    adapterLookup = adapters,
                    localStore = localStore,
                    pendingSyncLookup = FirestoreSyncPendingSyncLookup(database),
                )

            withRecordingDebugLog { logging ->
                val result = reconciler.reconcileFromCloudEntitySources("alice")

                assertEquals(1, result.upsertsSkipped)
                assertEquals(1, result.upsertsApplied)
                assertEquals(0, logging.debugCalls.size)
                assertEquals(
                    1,
                    logging.warningCalls.count { (_, msg) ->
                        msg.contains("utility_models") && msg.contains("dead-classifier")
                    },
                )
            }
        }

    @Test
    fun `parent decode failure stops dependent child upsert in event applier`() =
        runTest {
            val stateStore = TrackingSyncStateStore(initialSequence = 0)
            val telemetry = FakeTelemetry()
            val chatAdapter =
                FakeSyncAdapter<ChatEntity>(
                    collectionPath = "chats",
                    fromFirestoreResult =
                        ChatEntity(
                            id =
                                com.browntowndev.enclave.domain.model.chat
                                    .ChatId("c-1"),
                            name = "Chat",
                            created = java.util.Date(0L),
                            lastModified = java.util.Date(0L),
                            pinned = false,
                        ),
                )
            val messageAdapter = FakeSyncAdapter<ChatEntity>(collectionPath = "messages", fromFirestoreResult = null)
            val fileAdapter =
                FakeSyncAdapter<LibraryItemEntity>(
                    collectionPath = "message_files",
                    fromFirestoreResult =
                        LibraryItemEntity(
                            id = "f-1",
                            title = "p",
                            mimeType = "image/png",
                            segment = "MEDIA",
                            sourceKind = "STUDIO_MEDIA",
                            localUri = "u",
                            prompt = "p",
                            mediaType = "IMAGE",
                        ),
                )

            fun snapOf(data: Map<String, Any?>): DocumentSnapshot =
                mockk<DocumentSnapshot>(relaxed = true).also { snap ->
                    every { snap.exists() } returns true
                    every { snap.data } returns data
                    every { snap.getString("_sync_device_id") } returns null
                }

            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            every { firestore.document("users/alice/chats/c-1") } returns
                mockk<DocumentReference>().also { every { it.get() } returns Tasks.forResult(snapOf(mapOf("name" to "Chat"))) }
            every { firestore.document("users/alice/messages/m-1") } returns
                mockk<DocumentReference>().also {
                    every { it.get() } returns Tasks.forResult(snapOf(mapOf("content" to "orphan")))
                }
            every { firestore.document("users/alice/message_files/f-1") } returns
                mockk<DocumentReference>().also {
                    every { it.get() } returns Tasks.forResult(snapOf(mapOf("chat_id" to "c-1", "message_id" to "m-1")))
                }

            val applier =
                FirestoreSyncEventApplier(
                    sourceDocuments =
                        object : FirestoreSyncSourceDocumentStore {
                            override suspend fun getDocument(path: String): Map<String, Any?>? =
                                when (path) {
                                    "users/alice/messages/m-1" -> mapOf("chat_id" to "c-1", "content" to "orphan")
                                    "users/alice/message_files/f-1" -> mapOf("chat_id" to "c-1", "message_id" to "m-1")
                                    "users/alice/chats/c-1" -> mapOf("name" to "Chat")
                                    else -> null
                                }
                        },
                    localStore =
                        RoomFirestoreSyncLocalStore(
                            database = database,
                            firestore = firestore,
                            userIdProvider = { "alice" },
                            adapterLookup =
                                mapOf(
                                    "chats" to chatAdapter,
                                    "messages" to messageAdapter,
                                    "message_files" to fileAdapter,
                                ),
                            repairer = FakeFirestoreSensitiveFieldRepairer(),
                            embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
                            syncStateStore = stateStore,
                            pendingSyncLookup = FirestoreSyncPendingSyncLookup(database),
                        ),
                    stateStore = stateStore,
                    telemetry = telemetry,
                )

            withRecordingDebugLog { logging ->
                val result =
                    applier.apply(
                        userId = "alice",
                        event =
                            FirestoreSyncEvent(
                                sequence = 1,
                                schemaVersion = 1,
                                operation = "upsert",
                                collectionPath = "message_files",
                                entityType = "message_files",
                                entityId = "f-1",
                                entityPath = "users/alice/message_files/f-1",
                                sourceExists = true,
                                sourceUpdatedAt = 1700000001000L,
                                sourceDeleted = false,
                                deviceId = null,
                                clientMutationId = null,
                                triggerEventId = "event-1",
                                emittedAtMillis = 1700000001001L,
                            ),
                    )

                assertEquals(0, result.appliedCount)
                assertEquals(0, fileAdapter.upsertLocalCalls.size)
                assertEquals(1, telemetry.emittedEvents.size)
                val outcome = telemetry.emittedEvents.single() as OperationOutcome
                assertEquals(OperationName("sync.upsert.decode"), outcome.operationName)
                assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
                assertEquals(true, outcome.isTerminal)
                assertTrue(logging.warningCalls.any { (_, msg) -> msg.contains("messages/m-1") })
            }
        }

    @Test
    fun `event applier emits DecodeFailed outcome after transaction finishes and degrades emit failure to warning`() =
        runTest {
            val stateStore = TrackingSyncStateStore(initialSequence = 0)
            var inTransaction = false
            var emitCalledInsideTransaction: Boolean? = null
            val telemetry =
                object : Telemetry {
                    override suspend fun emit(event: TelemetryEvent) {
                        emitCalledInsideTransaction = inTransaction
                        throw IllegalStateException("outbox unavailable")
                    }

                    override suspend fun <T> trace(
                        span: TraceSpan,
                        block: suspend () -> T,
                    ): T = block()
                }
            val localStore =
                object : FirestoreSyncLocalStore {
                    override suspend fun upsert(
                        collectionPath: String,
                        entityId: String,
                        data: Map<String, Any?>,
                        eventDeviceId: String?,
                    ): UpsertLocalOutcome = UpsertLocalOutcome.DecodeFailed("bad payload $collectionPath/$entityId")

                    override suspend fun delete(
                        collectionPath: String,
                        entityId: String,
                    ) = Unit

                    override suspend fun <T> withTransaction(block: suspend () -> T): T {
                        inTransaction = true
                        return try {
                            block()
                        } finally {
                            inTransaction = false
                        }
                    }
                }
            val applier =
                FirestoreSyncEventApplier(
                    sourceDocuments =
                        object : FirestoreSyncSourceDocumentStore {
                            override suspend fun getDocument(path: String): Map<String, Any?>? = mapOf("name" to "cipher")
                        },
                    localStore = localStore,
                    stateStore = stateStore,
                    telemetry = telemetry,
                )

            withRecordingDebugLog { logging ->
                val result =
                    applier.apply(
                        userId = "alice",
                        event =
                            FirestoreSyncEvent(
                                sequence = 1,
                                schemaVersion = 1,
                                operation = "upsert",
                                collectionPath = "chats",
                                entityType = "chats",
                                entityId = "chat-tx",
                                entityPath = "users/alice/chats/chat-tx",
                                sourceExists = true,
                                sourceUpdatedAt = 1700000001000L,
                                sourceDeleted = false,
                                deviceId = null,
                                clientMutationId = null,
                                triggerEventId = "event-tx",
                                emittedAtMillis = 1700000001001L,
                            ),
                    )

                assertEquals(0, result.appliedCount)
                assertEquals(false, emitCalledInsideTransaction, "telemetry.emit must run outside withTransaction")
                assertTrue(
                    logging.warningCalls.any { (_, msg) -> msg.contains("Failed to emit sync decode outcome") },
                    "expected emit failure warning, got ${logging.warningCalls}",
                )
            }
        }

    @Test
    fun `applying a studio_gallery upsert fires the media download trigger`() =
        runTest {
            val entity =
                LibraryItemEntity(
                    id = "m1",
                    title = "p",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = "u",
                    prompt = "p",
                    mediaType = "IMAGE",
                )
            val adapter =
                FakeSyncAdapter<LibraryItemEntity>(
                    collectionPath = "studio_gallery",
                    fromFirestoreResult = entity,
                )

            val snapshot = mockk<DocumentSnapshot>()
            every { snapshot.exists() } returns true
            every { snapshot.data } returns mapOf("media_type" to "IMAGE")
            every { snapshot.getString("_sync_device_id") } returns null

            val docRef = mockk<DocumentReference>()
            val firestore = mockk<FirebaseFirestore>()
            every { firestore.document("users/alice/studio_gallery/m1") } returns docRef
            every { docRef.get() } returns Tasks.forResult(snapshot)

            var triggered = false
            val localStore =
                RoomFirestoreSyncLocalStore(
                    database = database,
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    adapterLookup = mapOf("studio_gallery" to adapter),
                    repairer = FakeFirestoreSensitiveFieldRepairer(),
                    embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
                    syncStateStore = TrackingSyncStateStore(initialSequence = 4),
                    // Real lookup over the empty database: pendingSync is 0, as the stub returned.
                    pendingSyncLookup = FirestoreSyncPendingSyncLookup(database),
                    mediaDownloadTrigger = { triggered = true },
                )

            // upsert() runs applyAdapterUpsert directly (no transaction wrapper), exercising the
            // post-apply collectionPath dispatch.
            val outcome =
                localStore.upsert(
                    collectionPath = "studio_gallery",
                    entityId = "m1",
                    data = mapOf("media_type" to "IMAGE"),
                    eventDeviceId = null,
                )

            assertEquals(UpsertLocalOutcome.Applied, outcome)
            assertEquals(true, triggered)
        }

    @Test
    fun `a handler-skipped upsert surfaces as Skipped and fires no post-apply side effects`() =
        runTest {
            val entity =
                LibraryItemEntity(
                    id = "m1",
                    title = "p",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = "u",
                    prompt = "p",
                    mediaType = "IMAGE",
                )
            val adapter =
                FakeSyncAdapter<LibraryItemEntity>(
                    collectionPath = "studio_gallery",
                    fromFirestoreResult = entity,
                )
            adapter.upsertLocalOutcome = UpsertLocalOutcome.Skipped("parent row missing")

            val snapshot = mockk<DocumentSnapshot>()
            every { snapshot.exists() } returns true
            every { snapshot.data } returns mapOf("media_type" to "IMAGE")
            every { snapshot.getString("_sync_device_id") } returns null

            val docRef = mockk<DocumentReference>()
            val firestore = mockk<FirebaseFirestore>()
            every { firestore.document("users/alice/studio_gallery/m1") } returns docRef
            every { docRef.get() } returns Tasks.forResult(snapshot)

            var triggered = false
            val localStore =
                RoomFirestoreSyncLocalStore(
                    database = database,
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    adapterLookup = mapOf("studio_gallery" to adapter),
                    repairer = FakeFirestoreSensitiveFieldRepairer(),
                    embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
                    syncStateStore = TrackingSyncStateStore(initialSequence = 4),
                    pendingSyncLookup = FirestoreSyncPendingSyncLookup(database),
                    mediaDownloadTrigger = { triggered = true },
                )

            val outcome =
                localStore.upsert(
                    collectionPath = "studio_gallery",
                    entityId = "m1",
                    data = mapOf("media_type" to "IMAGE"),
                    eventDeviceId = null,
                )

            assertEquals(UpsertLocalOutcome.Skipped("parent row missing"), outcome)
            assertEquals(false, triggered)
        }

    @Test
    fun `ENC-557 legacy enrolled api_keys event is skipped and the sequence advances past it`() =
        runTest {
            val stateStore = TrackingSyncStateStore(initialSequence = 4)
            val cryptoManager =
                FakeCryptoManagerPort().apply {
                    isDeviceKeyAvailableValue = true
                }
            val apiKeyManager = testApiKeyManager(scope = this)
            val handler =
                ApiKeySyncHandler(
                    testSyncContext(
                        apiKeyManager = apiKeyManager,
                        cryptoManager = cryptoManager,
                    ),
                )

            fun apiKeySnapshot(
                alias: String,
                ciphertext: ByteArray,
            ): DocumentSnapshot {
                val snapshot = mockk<DocumentSnapshot>()
                every { snapshot.exists() } returns true
                every { snapshot.id } returns alias
                // ENC-1389: decode snapshots are built from the data map, so
                // the Blob must ride the map like a real Firestore snapshot.
                every { snapshot.data } returns mapOf("alias" to alias, "encrypted_key" to Blob.fromBytes(ciphertext))
                every { snapshot.getString("_sync_device_id") } returns null
                every { snapshot.getBlob("encrypted_key") } returns Blob.fromBytes(ciphertext)
                return snapshot
            }

            fun docRefFor(
                alias: String,
                ciphertext: ByteArray,
            ): DocumentReference {
                val docRef = mockk<DocumentReference>()
                every { docRef.get() } returns Tasks.forResult(apiKeySnapshot(alias, ciphertext))
                return docRef
            }

            val firestore = mockk<FirebaseFirestore>()
            every { firestore.document("users/alice/api_keys/tavily_web_search") } returns
                docRefFor(ApiKeyManager.TAVILY_SEARCH_ALIAS, "enrolled-bytes".toByteArray())
            every { firestore.document("users/alice/api_keys/media-main") } returns
                docRefFor("media-main", "device-bytes".toByteArray())

            val localStore =
                RoomFirestoreSyncLocalStore(
                    database = database,
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    adapterLookup = mapOf("api_keys" to handler),
                    repairer = FakeFirestoreSensitiveFieldRepairer(),
                    embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
                    syncStateStore = stateStore,
                    pendingSyncLookup = FirestoreSyncPendingSyncLookup(database),
                )
            val applier =
                FirestoreSyncEventApplier(
                    sourceDocuments =
                        object : FirestoreSyncSourceDocumentStore {
                            override suspend fun getDocument(path: String): Map<String, Any?>? =
                                mapOf("alias" to path.substringAfterLast('/'))
                        },
                    localStore = localStore,
                    stateStore = stateStore,
                )

            fun apiKeyEvent(
                sequence: Long,
                entityId: String,
            ) = FirestoreSyncEvent(
                sequence = sequence,
                schemaVersion = 1,
                operation = "upsert",
                collectionPath = "api_keys",
                entityType = "api_keys",
                entityId = entityId,
                entityPath = "users/alice/api_keys/$entityId",
                sourceExists = true,
                sourceUpdatedAt = 1700000001000L + sequence,
                sourceDeleted = false,
                deviceId = null,
                clientMutationId = null,
                triggerEventId = "event-$sequence",
                emittedAtMillis = 1700000001001L + sequence,
            )

            // Legacy enrolled doc: decodes to a vault marker (Chomp fix: must
            // not throw), is skipped locally, and the sequence advances.
            cryptoManager.decryptResult = Result.success("vaulted:cred-tavily-1")
            val enrolledResult =
                applier.apply(userId = "alice", event = apiKeyEvent(5, ApiKeyManager.TAVILY_SEARCH_ALIAS))

            assertEquals(5L, enrolledResult.lastAppliedSequence)
            assertEquals(5L, stateStore.sequence)
            assertNull(apiKeyManager.get(ApiKeyManager.TAVILY_SEARCH_ALIAS))

            // The next event still applies normally after the skipped doc.
            cryptoManager.decryptResult = Result.success("media-secret")
            val deviceResult =
                applier.apply(userId = "alice", event = apiKeyEvent(6, "media-main"))

            assertEquals(6L, deviceResult.lastAppliedSequence)
            assertEquals(6L, stateStore.sequence)
            assertEquals("media-secret", apiKeyManager.get("media-main"))
        }
}

private class TrackingSyncStateStore(
    initialSequence: Long,
) : FirestoreSyncStateStore() {
    var sequence: Long = initialSequence

    override suspend fun lastAppliedSequence(userId: String): Long = sequence

    override suspend fun setLastAppliedSequence(
        userId: String,
        sequence: Long,
    ) {
        this.sequence = sequence
    }

    override suspend fun deviceId(): String = "device-a"
}

@ExtendWith(RobolectricExtension::class)
@org.robolectric.annotation.Config(sdk = [34])
@org.junit.jupiter.api.Tag("slow")
class FirestoreBackedSyncEventQueryGatewayListenerTest {
    private fun listenForListenerError(
        externalScope: CoroutineScope,
        telemetry: FakeTelemetry,
    ): EventListener<QuerySnapshot> {
        val firestore = mockk<FirebaseFirestore>()
        val collection = mockk<CollectionReference>()
        val query = mockk<Query>()
        val registration = mockk<ListenerRegistration>()
        var callback: EventListener<QuerySnapshot>? = null
        every { firestore.collection("users/alice/sync_events") } returns collection
        every { collection.whereGreaterThan("sequence", 0L) } returns query
        every { query.orderBy("sequence") } returns query
        every { query.limit(any<Long>()) } returns query
        @Suppress("UNCHECKED_CAST")
        every { query.addSnapshotListener(any<EventListener<QuerySnapshot>>()) } answers {
            callback = args[0] as EventListener<QuerySnapshot>
            registration
        }
        every { registration.remove() } returns Unit
        val gateway =
            FirestoreBackedSyncEventQueryGateway(
                firestoreProvider = { firestore },
                externalScope = externalScope,
                emitter =
                    SyncExpectedFailureEmitter(
                        telemetry,
                        SystemClock(),
                        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                    ),
            )

        gateway.listen(
            FirestoreSyncEventFeedClient.QueryShape(
                collectionPath = "users/alice/sync_events",
                filter = "sequence > 0",
                orderBy = "sequence",
                limit = 50L,
            ),
        ) {}
        return requireNotNull(callback) { "sync_events listener must register a snapshot callback" }
    }

    @Test
    fun `sync_events listener error emits one expected listener outcome`() {
        val telemetry = FakeTelemetry()
        val callback =
            listenForListenerError(
                externalScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                telemetry = telemetry,
            )
        callback.onEvent(
            null,
            FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
        )

        val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
        assertEquals(OPERATION_SYNC_LISTENER, outcome.operationName.value)
        assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
        assertEquals(OperationErrorType.AUTH_NOT_ENTITLED, outcome.errorType)
    }

    @Test
    fun `sync_events listener error with cancelled scope emits nothing`() {
        val telemetry = FakeTelemetry()
        val job = SupervisorJob()
        job.cancel()
        val callback =
            listenForListenerError(
                externalScope = CoroutineScope(job),
                telemetry = telemetry,
            )
        callback.onEvent(null, mockk<FirebaseFirestoreException>(relaxed = true))

        assertTrue(telemetry.emittedEvents.filterIsInstance<OperationOutcome>().isEmpty())
    }
}
