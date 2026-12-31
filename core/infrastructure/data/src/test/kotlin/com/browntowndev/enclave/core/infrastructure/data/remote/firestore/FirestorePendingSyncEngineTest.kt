@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (FirebaseFirestore), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRepairer
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class FirestorePendingSyncEngineTest {
    @Test
    fun `empty adapter payload stays pending because no cloud write occurred`() =
        runTest {
            val adapter = EmptyPayloadAdapter()
            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            every { firestore.runBatch(any()) } returns Tasks.forResult(null)
            // Identity outbound repair, matching the previous `answers { thirdArg() }` stub.
            val repairer = FakeFirestoreSensitiveFieldRepairer()
            val ctx = testSyncContext(firestore = firestore, repairer = repairer, userId = "alice")
            val engine =
                FirestorePendingSyncEngine(
                    ctx = ctx,
                    adapters = listOf(adapter),
                    syncStateStore = DeterministicPendingSyncStateStore(),
                )

            val result = engine.syncPendingChanges(userId = "alice")

            assertTrue(result.isSuccess)
            assertEquals(listOf("child-1"), adapter.claimed)
            assertEquals(emptyList<String>(), adapter.markedSynced)
        }

    @Test
    fun `syncPendingChanges aborts when activeOwnerUid belongs to another account`() =
        runTest {
            val adapter = EmptyPayloadAdapter()
            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            val stateStore = DeterministicPendingSyncStateStore()
            stateStore.setActiveOwnerUid("alice")
            val ctx =
                testSyncContext(
                    firestore = firestore,
                    repairer = FakeFirestoreSensitiveFieldRepairer(),
                    userId = "bob",
                )
            val engine =
                FirestorePendingSyncEngine(
                    ctx = ctx,
                    adapters = listOf(adapter),
                    syncStateStore = stateStore,
                )

            val result = engine.syncPendingChanges(userId = "bob")

            assertTrue(result.isFailure)
            assertTrue(adapter.claimed.isEmpty())
        }

    @Test
    fun `pending batch whose LocalDataOwner uid differs from signed-in uid uploads nothing`() =
        runTest {
            val adapter = PayloadAdapter()
            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            every { firestore.runBatch(any()) } returns Tasks.forResult(null)
            val telemetry = FakeTelemetry()
            val owner =
                LocalDataOwner(
                    FakeSettingsPort(initial = SettingsData(localDataOwnerUid = "alice")),
                )
            val ctx =
                testSyncContext(
                    firestore = firestore,
                    repairer = FakeFirestoreSensitiveFieldRepairer(),
                    userId = "bob",
                    emitter =
                        SyncExpectedFailureEmitter(
                            telemetry,
                            SystemClock(),
                            CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                        ),
                    localDataOwner = owner,
                )
            val engine =
                FirestorePendingSyncEngine(
                    ctx = ctx,
                    adapters = listOf(adapter),
                    syncStateStore = DeterministicPendingSyncStateStore(),
                )

            val result = engine.syncPendingChanges(userId = "bob")

            assertTrue(result.isFailure, "result=$result")
            assertTrue(adapter.markedSynced.isEmpty(), "nothing may be marked synced, got ${adapter.markedSynced}")
            assertTrue(
                telemetry.emittedOperationOutcomes.isNotEmpty(),
                "owner mismatch must record telemetry",
            )
        }

    @Test
    fun `oversize entity boundary failure is contained to that entity`() =
        runTest {
            val adapter = TwoEntityAdapter()
            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            every { firestore.runBatch(any()) } returns Tasks.forResult(null)
            val port = FakeUserContentPort()
            val telemetry = FakeTelemetry()
            val ctx =
                testSyncContext(
                    firestore = firestore,
                    repairer = realRepairer(port),
                    userId = "alice",
                    emitter = failureEmitter(telemetry),
                )
            val engine =
                FirestorePendingSyncEngine(
                    ctx = ctx,
                    adapters = listOf(adapter),
                    syncStateStore = DeterministicPendingSyncStateStore(),
                )

            val result = engine.syncPendingChanges(userId = "alice")

            assertTrue(result.isSuccess, "result=$result")
            assertEquals(listOf("good-1"), adapter.markedSynced)
            val hydrationOutcomes =
                telemetry.emittedOperationOutcomes.filter {
                    it.operationName == OperationName(OPERATION_SENSITIVE_HYDRATION)
                }
            assertEquals(1, hydrationOutcomes.size, "outcomes=${telemetry.emittedOperationOutcomes}")
        }

    @Test
    fun `adapter LocalDataOwner mismatch aborts before encrypt and write`() =
        runTest {
            val adapter = PayloadAdapter()
            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            every { firestore.runBatch(any()) } returns Tasks.forResult(null)
            val port = FakeUserContentPort()
            val telemetry = FakeTelemetry()
            val ctx =
                testSyncContext(
                    firestore = firestore,
                    repairer = realRepairer(port),
                    userId = "alice",
                    emitter = failureEmitter(telemetry),
                    localDataOwner = ownerWith("carol"),
                )
            val engine =
                FirestorePendingSyncEngine(
                    ctx = ctx,
                    adapters = listOf(adapter),
                    syncStateStore = DeterministicPendingSyncStateStore(),
                )

            val result = engine.syncPendingChanges(userId = "alice")

            assertTrue(result.isFailure, "result=$result")
            assertEquals(0, port.encryptCallCount)
            verify(exactly = 0) { firestore.runBatch(any()) }
            assertTrue(adapter.markedSynced.isEmpty())
            assertTrue(telemetry.emittedOperationOutcomes.isNotEmpty(), "owner mismatch must record telemetry")
        }

    @Test
    fun `adapter signed-in uid mismatch aborts before encrypt and write`() =
        runTest {
            val adapter = PayloadAdapter()
            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            every { firestore.runBatch(any()) } returns Tasks.forResult(null)
            val port = FakeUserContentPort()
            val telemetry = FakeTelemetry()
            var providerCalls = 0
            val ctx =
                testSyncContext(
                    firestore = firestore,
                    repairer = realRepairer(port),
                    emitter = failureEmitter(telemetry),
                    userIdProviderOverride = {
                        providerCalls += 1
                        if (providerCalls == 1) "alice" else "bob"
                    },
                )
            val engine =
                FirestorePendingSyncEngine(
                    ctx = ctx,
                    adapters = listOf(adapter),
                    syncStateStore = DeterministicPendingSyncStateStore(),
                )

            val result = engine.syncPendingChanges(userId = "alice")

            assertTrue(result.isFailure, "result=$result")
            assertEquals(0, port.encryptCallCount)
            verify(exactly = 0) { firestore.runBatch(any()) }
            assertTrue(adapter.markedSynced.isEmpty())
            assertTrue(telemetry.emittedOperationOutcomes.isNotEmpty(), "owner mismatch must record telemetry")
        }

    @Test
    fun `entities LocalDataOwner mismatch aborts before encrypt and write`() =
        runTest {
            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            every { firestore.runBatch(any()) } returns Tasks.forResult(null)
            val port = FakeUserContentPort()
            val telemetry = FakeTelemetry()
            val ctx =
                testSyncContext(
                    firestore = firestore,
                    repairer = realRepairer(port),
                    userId = "alice",
                    emitter = failureEmitter(telemetry),
                    localDataOwner = ownerWith("carol"),
                )
            val engine =
                FirestorePendingSyncEngine(
                    ctx = ctx,
                    adapters = emptyList(),
                    syncStateStore = DeterministicPendingSyncStateStore(),
                )

            val result =
                engine.syncEntitiesToCloud(
                    userId = "alice",
                    chats = emptyList(),
                    messages = listOf(testMessage("msg-1", "hello")),
                )

            assertTrue(result.isFailure, "result=$result")
            assertEquals(0, port.encryptCallCount)
            verify(exactly = 0) { firestore.runBatch(any()) }
            assertTrue(telemetry.emittedOperationOutcomes.isNotEmpty(), "owner mismatch must record telemetry")
        }

    @Test
    fun `entities signed-in uid mismatch aborts before encrypt and write`() =
        runTest {
            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            every { firestore.runBatch(any()) } returns Tasks.forResult(null)
            val port = FakeUserContentPort()
            val telemetry = FakeTelemetry()
            var providerCalls = 0
            val ctx =
                testSyncContext(
                    firestore = firestore,
                    repairer = realRepairer(port),
                    emitter = failureEmitter(telemetry),
                    userIdProviderOverride = {
                        providerCalls += 1
                        if (providerCalls == 1) "alice" else "bob"
                    },
                )
            val engine =
                FirestorePendingSyncEngine(
                    ctx = ctx,
                    adapters = emptyList(),
                    syncStateStore = DeterministicPendingSyncStateStore(),
                )

            val result =
                engine.syncEntitiesToCloud(
                    userId = "alice",
                    chats = emptyList(),
                    messages = listOf(testMessage("msg-1", "hello")),
                )

            assertTrue(result.isFailure, "result=$result")
            assertEquals(0, port.encryptCallCount)
            verify(exactly = 0) { firestore.runBatch(any()) }
            assertTrue(telemetry.emittedOperationOutcomes.isNotEmpty(), "owner mismatch must record telemetry")
        }

    private fun realRepairer(port: FakeUserContentPort): FirestoreSensitiveFieldRepairer =
        FirestoreSensitiveFieldRepairer(
            StaticSensitiveFieldCatalog(),
            SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService()),
            port,
        )

    private fun failureEmitter(telemetry: FakeTelemetry): SyncExpectedFailureEmitter =
        SyncExpectedFailureEmitter(
            telemetry,
            SystemClock(),
            CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )

    private fun ownerWith(uid: String): LocalDataOwner =
        LocalDataOwner(FakeSettingsPort(initial = SettingsData(localDataOwnerUid = uid)))

    private fun testMessage(
        id: String,
        text: String,
    ): Message =
        Message(
            id = MessageId(id),
            chatId = ChatId("chat-1"),
            content = Content(text = text),
            role = Role.USER,
            createdAt = 1000L,
        )

    @Test
    fun `pending batch with matching LocalDataOwner uid uploads normally`() =
        runTest {
            val adapter = PayloadAdapter()
            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            every { firestore.runBatch(any()) } returns Tasks.forResult(null)
            val owner =
                LocalDataOwner(
                    FakeSettingsPort(initial = SettingsData(localDataOwnerUid = "alice")),
                )
            val ctx =
                testSyncContext(
                    firestore = firestore,
                    repairer = FakeFirestoreSensitiveFieldRepairer(),
                    userId = "alice",
                    localDataOwner = owner,
                )
            val engine =
                FirestorePendingSyncEngine(
                    ctx = ctx,
                    adapters = listOf(adapter),
                    syncStateStore = DeterministicPendingSyncStateStore(),
                )

            val result = engine.syncPendingChanges(userId = "alice")

            assertTrue(result.isSuccess, "result=$result")
            assertEquals(listOf("child-1"), adapter.markedSynced)
        }
}

private class TwoEntityAdapter : EntitySyncAdapter<String> {
    val markedSynced = mutableListOf<String>()
    private val textById =
        mapOf(
            "bad-1" to "x".repeat(524_289),
            "good-1" to "hello",
        )
    override val collectionPath: String = "messages"

    override suspend fun claimPending() = Unit

    override suspend fun getClaimedForSync(): List<String> = listOf("bad-1", "good-1")

    override suspend fun markSynced(entities: List<String>) {
        markedSynced += entities
    }

    override suspend fun toFirestore(local: String): Map<String, Any?> =
        mapOf("content" to textById.getValue(local), "role" to "user")

    override fun fromFirestore(doc: DocumentSnapshot): String? = doc.id

    override suspend fun upsertLocal(
        entity: String,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome = UpsertLocalOutcome.Applied

    override suspend fun deleteLocal(id: String) = Unit

    override fun getEntityId(entity: String): String = entity
}

private class PayloadAdapter : EntitySyncAdapter<String> {
    val claimed = mutableListOf<String>()
    val markedSynced = mutableListOf<String>()
    override val collectionPath: String = "chats"

    override suspend fun claimPending() = Unit

    override suspend fun getClaimedForSync(): List<String> = listOf("child-1").also { claimed += it }

    override suspend fun markSynced(entities: List<String>) {
        markedSynced += entities
    }

    override suspend fun toFirestore(local: String): Map<String, Any?> = mapOf("name" to "Chat One")

    override fun fromFirestore(doc: DocumentSnapshot): String? = doc.id

    override suspend fun upsertLocal(
        entity: String,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome = UpsertLocalOutcome.Applied

    override suspend fun deleteLocal(id: String) = Unit

    override fun getEntityId(entity: String): String = entity
}

private class EmptyPayloadAdapter : EntitySyncAdapter<String> {
    val claimed = mutableListOf<String>()
    val markedSynced = mutableListOf<String>()
    override val collectionPath: String = "message_files"

    override suspend fun claimPending() = Unit

    override suspend fun getClaimedForSync(): List<String> = listOf("child-1").also { claimed += it }

    override suspend fun markSynced(entities: List<String>) {
        markedSynced += entities
    }

    override suspend fun toFirestore(local: String): Map<String, Any?> = emptyMap()

    override fun fromFirestore(doc: DocumentSnapshot): String? = doc.id

    override suspend fun upsertLocal(
        entity: String,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome = UpsertLocalOutcome.Applied

    override suspend fun deleteLocal(id: String) = Unit

    override fun getEntityId(entity: String): String = entity
}

private class DeterministicPendingSyncStateStore : FirestoreSyncStateStore() {
    override suspend fun deviceId(): String = "device-a"

    override fun newClientMutationId(): String = "mutation-a"

    override fun currentTimeMillis(): Long = 1700000001000L
}
