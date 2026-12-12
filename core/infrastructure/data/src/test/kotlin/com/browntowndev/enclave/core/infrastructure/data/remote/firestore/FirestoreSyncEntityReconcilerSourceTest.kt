@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for Firebase Firestore SDK types, which have no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SnapshotMetadata
import com.google.firebase.firestore.Source
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
@Tag("slow")
class FirestoreSyncEntityReconcilerSourceTest {
    private object RecordingLocalStore : FirestoreSyncLocalStore {
        val deletes = mutableListOf<String>()

        override suspend fun upsert(
            collectionPath: String,
            entityId: String,
            data: Map<String, Any?>,
            eventDeviceId: String?,
        ) = Unit

        override suspend fun delete(
            collectionPath: String,
            entityId: String,
        ) {
            deletes += entityId
        }

        override suspend fun withTransaction(block: suspend () -> Unit) = block()
    }

    private fun reconcilerWithSnapshot(snapshot: QuerySnapshot): FirestoreSyncEntityReconciler {
        val firestore = mockk<FirebaseFirestore>(relaxed = true)
        val query = mockk<Query>(relaxed = true)
        val collection = mockk<CollectionReference>(relaxed = true)
        every { firestore.collection(any<String>()) } returns collection
        every { collection.limit(any()) } returns query
        every { query.get(Source.SERVER) } returns Tasks.forResult(snapshot)
        val adapter = mockk<EntitySyncAdapter<*>>(relaxed = true)
        return FirestoreSyncEntityReconciler(
            firestore = firestore,
            ctx = mockk(relaxed = true),
            adapterLookup = mapOf("chats" to adapter),
            localStore = RecordingLocalStore,
            pendingSyncLookup = mockk(relaxed = true),
            loggingPort = FakeLoggingPort(),
        )
    }

    @Test
    fun `cached reconciliation page aborts instead of inferring remote deletions`() =
        runTest {
            RecordingLocalStore.deletes.clear()
            val metadata = mockk<SnapshotMetadata>(relaxed = true)
            every { metadata.isFromCache } returns true
            val snapshot = mockk<QuerySnapshot>(relaxed = true)
            every { snapshot.metadata } returns metadata
            every { snapshot.documents } returns emptyList()
            every { snapshot.size() } returns 0
            val reconciler = reconcilerWithSnapshot(snapshot)

            val failure =
                runCatching { reconciler.reconcileFromCloudEntitySources("user-1") }.exceptionOrNull()

            assertTrue(failure is IllegalStateException, "expected abort, was $failure")
            assertEquals(emptyList<String>(), RecordingLocalStore.deletes.toList())
        }
}
