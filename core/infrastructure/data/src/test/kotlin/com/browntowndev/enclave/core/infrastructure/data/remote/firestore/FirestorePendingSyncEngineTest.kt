@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (FirebaseFirestore), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import io.mockk.every
import io.mockk.mockk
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
