@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for Firebase Firestore SDK types, which have no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import android.database.sqlite.SQLiteConstraintException
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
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

    /** Local store that fails one collection's writes the way Room's FK constraint does. */
    private class FkFailingLocalStore(
        private val failingCollection: String,
    ) : FirestoreSyncLocalStore {
        val upserts = mutableListOf<Pair<String, String>>()

        override suspend fun upsert(
            collectionPath: String,
            entityId: String,
            data: Map<String, Any?>,
            eventDeviceId: String?,
        ) {
            if (collectionPath == failingCollection) {
                throw SQLiteConstraintException("FOREIGN KEY constraint failed")
            }
            upserts += collectionPath to entityId
        }

        override suspend fun delete(
            collectionPath: String,
            entityId: String,
        ) = Unit

        override suspend fun withTransaction(block: suspend () -> Unit) = block()
    }

    private fun snapshotOf(documents: List<DocumentSnapshot>): QuerySnapshot {
        val metadata = mockk<SnapshotMetadata>(relaxed = true)
        every { metadata.isFromCache } returns false
        val snapshot = mockk<QuerySnapshot>(relaxed = true)
        every { snapshot.metadata } returns metadata
        every { snapshot.documents } returns documents
        every { snapshot.size() } returns documents.size
        return snapshot
    }

    private fun document(
        id: String,
        data: Map<String, Any?>,
    ): DocumentSnapshot {
        val doc = mockk<DocumentSnapshot>(relaxed = true)
        every { doc.id } returns id
        every { doc.data } returns data
        every { doc.exists() } returns true
        every { doc.getString("_sync_device_id") } returns null
        return doc
    }

    private fun firestoreReturning(snapshotsByPath: Map<String, QuerySnapshot>): FirebaseFirestore {
        val firestore = mockk<FirebaseFirestore>(relaxed = true)
        snapshotsByPath.forEach { (path, snapshot) ->
            val query = mockk<Query>(relaxed = true)
            val collection = mockk<CollectionReference>(relaxed = true)
            every { collection.limit(any()) } returns query
            every { query.get(Source.SERVER) } returns Tasks.forResult(snapshot)
            every { firestore.collection(path) } returns collection
        }
        return firestore
    }

    @Test
    fun `reconciliation skips a doc that fails to apply and completes the remaining collections`() =
        runTest {
            val localStore = FkFailingLocalStore(failingCollection = "api_model_configs")
            val loggingPort = FakeLoggingPort()
            val firestore =
                firestoreReturning(
                    mapOf(
                        "users/user-1/api_credentials" to
                            snapshotOf(listOf(document("cred-1", mapOf("provider" to "OPENAI")))),
                        "users/user-1/api_model_configs" to
                            snapshotOf(
                                listOf(document("orphan-config", mapOf("api_credentials_id" to "missing-cred"))),
                            ),
                        "users/user-1/default_models" to
                            snapshotOf(listOf(document("default-1", emptyMap()))),
                    ),
                )
            val adapter = mockk<EntitySyncAdapter<*>>(relaxed = true)
            val reconciler =
                FirestoreSyncEntityReconciler(
                    firestore = firestore,
                    ctx = testSyncContext(),
                    adapterLookup =
                        mapOf(
                            "api_credentials" to adapter,
                            "api_model_configs" to adapter,
                            "default_models" to adapter,
                        ),
                    localStore = localStore,
                    pendingSyncLookup = mockk(relaxed = true),
                    loggingPort = loggingPort,
                )

            val result = reconciler.reconcileFromCloudEntitySources("user-1")

            assertEquals(2, result.upsertsApplied)
            assertEquals(1, result.upsertsSkipped)
            assertEquals(
                listOf("api_credentials" to "cred-1", "default_models" to "default-1"),
                localStore.upserts.toList(),
            )
            assertTrue(
                loggingPort.warningWithThrowableCalls.any { call ->
                    call.message.contains("api_model_configs") && call.message.contains("orphan-config")
                },
                "expected a skip warning naming the collection and doc, was ${loggingPort.warningWithThrowableCalls}",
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
