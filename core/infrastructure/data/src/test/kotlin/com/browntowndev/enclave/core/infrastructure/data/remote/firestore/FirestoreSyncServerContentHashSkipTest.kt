@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (FirebaseFirestore /
// DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.application.port.content.UserContentTarget
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.FIRESTORE_ENVELOPE_FORMAT_FIELD
import com.browntowndev.enclave.core.infrastructure.data.remote.FIRESTORE_ENVELOPE_FORMAT_V2
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRepairer
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.serverFieldHashKey
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.repository.createFrameworkInMemoryEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.security.MessageDigest
import java.util.Date

/**
 * ENC-1393 end-to-end (store level): a v2 doc applied twice decrypts via the
 * server only on the first apply; the second apply reuses the Room value via
 * the sidecar hash. A cleared field (hash absent inbound) removes its sidecar
 * row and decrypts nothing.
 */
@ExtendWith(RobolectricExtension::class)
class FirestoreSyncServerContentHashSkipTest {
    private lateinit var database: EnclaveDatabase
    private lateinit var port: FakeUserContentPort
    private lateinit var localStore: RoomFirestoreSyncLocalStore
    private lateinit var adapter: ChatRoomAdapter
    private var nextFirestore: () -> FirebaseFirestore = { error("firestore not set") }

    @BeforeEach
    fun setup() {
        database =
            createFrameworkInMemoryEnclaveDatabase(
                ApplicationProvider.getApplicationContext(),
            )
        port = FakeUserContentPort()
        port.plaintextByTarget[UserContentTarget("chats", "chat-1", "name")] = "My Chat"
        val healer = SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService())
        val repairer =
            FirestoreSensitiveFieldRepairer(
                StaticSensitiveFieldCatalog(),
                healer,
                port,
                RoomServerContentHashCache(
                    database,
                    healer,
                    SyncExpectedFailureEmitter(
                        FakeTelemetry(),
                        SystemClock(),
                        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                    ),
                ),
            )
        adapter = ChatRoomAdapter(database)
        localStore =
            RoomFirestoreSyncLocalStore(
                database = database,
                firestoreProvider = { nextFirestore() },
                userIdProvider = { "alice" },
                adapterLookup = mapOf("chats" to adapter),
                repairer = repairer,
                embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
                syncStateStore = FakeSyncStateStore(),
                pendingSyncLookup = FirestoreSyncPendingSyncLookup(database),
            )
    }

    @AfterEach
    fun tearDown() {
        database.close()
    }

    private fun sha3Hex(plaintext: String): String {
        val digest = MessageDigest.getInstance("SHA3-256").digest(plaintext.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private fun chatDoc(): Map<String, Any?> =
        mapOf(
            FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
            serverFieldHashKey("name") to sha3Hex("My Chat"),
            "created_at" to 5L,
        )

    private fun firestoreFor(docData: Map<String, Any?>): FirebaseFirestore {
        val snapshot = mockk<DocumentSnapshot>()
        every { snapshot.exists() } returns true
        every { snapshot.data } returns docData
        every { snapshot.getString("_sync_device_id") } returns null
        val docRef = mockk<DocumentReference>(relaxed = true)
        every { docRef.get() } returns Tasks.forResult(snapshot)
        val firestore = mockk<FirebaseFirestore>()
        every { firestore.document("users/alice/chats/chat-1") } returns docRef
        return firestore
    }

    private suspend fun applyChat(docData: Map<String, Any?>): UpsertLocalOutcome {
        nextFirestore = { firestoreFor(docData) }
        return database.withTransaction {
            localStore.upsert(
                collectionPath = "chats",
                entityId = "chat-1",
                data = docData,
                eventDeviceId = "device-b",
            )
        }
    }

    @Test
    @DisplayName("SCN-HASH-SKIP-001")
    fun scnHashSkip001_secondApplyWithSameHashMakesZeroServerDecryptCalls() =
        runTest {
            val first = applyChat(chatDoc())
            assertTrue(first is UpsertLocalOutcome.Applied, "first=$first")
            assertEquals(1, port.decryptCallCount)
            assertEquals("PCENC:v1:aes-gcm:My Chat", database.chatDao().getChatById(ChatId("chat-1"))?.name)
            assertEquals(
                sha3Hex("My Chat"),
                database.serverContentHashDao().getHash("chats", "chat-1", "name"),
            )

            port.clearCallRecords()
            val second = applyChat(chatDoc())

            assertTrue(second is UpsertLocalOutcome.Applied, "second=$second")
            assertEquals(0, port.decryptCallCount)
            assertTrue(port.decryptBatchCallTargets.isEmpty())
            assertEquals("PCENC:v1:aes-gcm:My Chat", database.chatDao().getChatById(ChatId("chat-1"))?.name)
        }

    @Test
    @DisplayName("SCN-HASH-SKIP-002")
    fun scnHashSkip002_clearedFieldRemovesSidecarRowWithoutDecrypt() =
        runTest {
            val first = applyChat(chatDoc())
            assertTrue(first is UpsertLocalOutcome.Applied, "first=$first")

            port.clearCallRecords()
            val clearedDoc =
                mapOf<String, Any?>(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    "created_at" to 6L,
                )
            val second = applyChat(clearedDoc)

            assertTrue(second is UpsertLocalOutcome.Applied, "second=$second")
            assertEquals(0, port.decryptCallCount)
            assertNull(database.serverContentHashDao().getHash("chats", "chat-1", "name"))
            // The fake adapter mirrors handler semantics: absent field clears the Room value.
            assertEquals("", database.chatDao().getChatById(ChatId("chat-1"))?.name)
        }

    @Test
    @DisplayName("SCN-HASH-SKIP-003")
    fun scnHashSkip003_changedHashDecryptsViaServerAgain() =
        runTest {
            val first = applyChat(chatDoc())
            assertTrue(first is UpsertLocalOutcome.Applied, "first=$first")

            port.plaintextByTarget[UserContentTarget("chats", "chat-1", "name")] = "Renamed Chat"
            port.clearCallRecords()
            val changedDoc =
                mapOf<String, Any?>(
                    FIRESTORE_ENVELOPE_FORMAT_FIELD to FIRESTORE_ENVELOPE_FORMAT_V2,
                    serverFieldHashKey("name") to sha3Hex("Renamed Chat"),
                    "created_at" to 6L,
                )
            val second = applyChat(changedDoc)

            assertTrue(second is UpsertLocalOutcome.Applied, "second=$second")
            assertEquals(1, port.decryptCallCount)
            assertEquals("PCENC:v1:aes-gcm:Renamed Chat", database.chatDao().getChatById(ChatId("chat-1"))?.name)
            assertEquals(
                sha3Hex("Renamed Chat"),
                database.serverContentHashDao().getHash("chats", "chat-1", "name"),
            )
        }

    @Test
    @DisplayName("SCN-HASH-SKIP-004")
    fun scnHashSkip004_locallyEditedRoomValueDecryptsViaServerAndServerWins() =
        runTest {
            val first = applyChat(chatDoc())
            assertTrue(first is UpsertLocalOutcome.Applied, "first=$first")
            val stored = database.chatDao().getChatById(ChatId("chat-1"))
            database.chatDao().upsert(stored!!.copy(name = "PCENC:v1:aes-gcm:Local Edit"))

            port.clearCallRecords()
            val second = applyChat(chatDoc())

            assertTrue(second is UpsertLocalOutcome.Applied, "second=$second")
            assertEquals(1, port.decryptCallCount)
            assertEquals(
                listOf(UserContentTarget("chats", "chat-1", "name")),
                port.decryptBatchCallTargets.single(),
            )
            assertEquals("PCENC:v1:aes-gcm:My Chat", database.chatDao().getChatById(ChatId("chat-1"))?.name)
        }

    @Test
    @DisplayName("SCN-HASH-SKIP-005")
    fun scnHashSkip005_entityDeleteDropsSidecarRowsEndToEnd() =
        runTest {
            val first = applyChat(chatDoc())
            assertTrue(first is UpsertLocalOutcome.Applied, "first=$first")
            assertEquals(
                sha3Hex("My Chat"),
                database.serverContentHashDao().getHash("chats", "chat-1", "name"),
            )

            localStore.delete("chats", "chat-1")

            assertNull(database.serverContentHashDao().getHash("chats", "chat-1", "name"))
            assertNull(database.chatDao().getChatById(ChatId("chat-1")))
        }

    @Test
    @DisplayName("SCN-HASH-SKIP-006")
    fun scnHashSkip006_skippedOutcomeRecordsNoSidecarRows() =
        runTest {
            adapter.upsertOutcome = UpsertLocalOutcome.Skipped("test-skip")

            val outcome = applyChat(chatDoc())

            assertTrue(outcome is UpsertLocalOutcome.Skipped, "outcome=$outcome")
            assertNull(database.serverContentHashDao().getHash("chats", "chat-1", "name"))
        }

    @Test
    @DisplayName("SCN-HASH-SKIP-007")
    fun scnHashSkip007_decodeFailedOutcomeRecordsNoSidecarRows() =
        runTest {
            adapter.decodeReturnsNull = true

            val outcome = applyChat(chatDoc())

            assertTrue(outcome is UpsertLocalOutcome.DecodeFailed, "outcome=$outcome")
            assertNull(database.serverContentHashDao().getHash("chats", "chat-1", "name"))
        }

    private class ChatRoomAdapter(
        private val database: EnclaveDatabase,
    ) : EntitySyncAdapter<ChatEntity> {
        var upsertOutcome: UpsertLocalOutcome = UpsertLocalOutcome.Applied
        var decodeReturnsNull: Boolean = false

        override val collectionPath: String = "chats"

        override suspend fun claimPending() = Unit

        override suspend fun getClaimedForSync(): List<ChatEntity> = emptyList()

        override suspend fun markSynced(entities: List<ChatEntity>) = Unit

        override suspend fun toFirestore(local: ChatEntity): Map<String, Any?> = emptyMap()

        override fun fromFirestore(doc: DocumentSnapshot): ChatEntity? {
            if (decodeReturnsNull) return null
            return ChatEntity(
                id = ChatId(doc.id),
                name = doc.getString("name") ?: "",
                created = Date(0),
                lastModified = Date(doc.getLong("created_at") ?: 0L),
                pinned = false,
            )
        }

        override suspend fun upsertLocal(
            entity: ChatEntity,
            doc: DocumentSnapshot,
            overwrite: Boolean,
        ): UpsertLocalOutcome {
            if (upsertOutcome is UpsertLocalOutcome.Applied) {
                database.chatDao().upsert(entity)
            }
            return upsertOutcome
        }

        override suspend fun deleteLocal(id: String) {
            database.chatDao().delete(database.chatDao().getChatById(ChatId(id)) ?: return)
        }

        override fun getEntityId(entity: ChatEntity): String = entity.id.value
    }
}
