@file:Suppress("ForbiddenMockKInTests")
// MockK is retained only for Firebase Firestore CollectionReference/QuerySnapshot SDK types, which have no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.remote.createTestFirestoreDataSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
@Tag("slow")
class FirestoreCloudPurgeClientTest {
    @Test
    fun `deleteUserAccount rejects signed-out caller without invoking callable`() =
        runTest {
            var callableInvoked = false
            val dataSource =
                createTestFirestoreDataSource(
                    firestore = mockk(relaxed = true),
                    userIdProvider = { null },
                    externalScope = TestScope(UnconfinedTestDispatcher()),
                    deleteAccountCallable = { callableInvoked = true },
                )

            val result = dataSource.deleteUserAccount()

            assertTrue(result.isFailure)
            assertFalse(callableInvoked)
        }

    @Test
    fun `deleteAllChatsFromCloud queries vision_analysis instead of message_vision_analysis`() =
        runTest {
            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            val queriedCollections = mutableListOf<String>()
            val emptySnapshot = mockk<QuerySnapshot>(relaxed = true)
            every { emptySnapshot.documents } returns emptyList()
            every { firestore.collection(any()) } answers {
                queriedCollections += firstArg<String>()
                mockk<CollectionReference>(relaxed = true).apply {
                    every { limit(any()) } returns this
                    every { get(Source.SERVER) } returns Tasks.forResult(emptySnapshot)
                }
            }
            val dataSource =
                createTestFirestoreDataSource(
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    externalScope = TestScope(UnconfinedTestDispatcher()),
                )

            val result = dataSource.deleteAllChatsFromCloud(cutoffMillis = 1_700_000_000_000L)

            assertTrue(result.isSuccess)
            assertTrue(queriedCollections.contains("users/alice/vision_analysis"))
            assertFalse(queriedCollections.contains("users/alice/message_vision_analysis"))
            assertEquals(10, queriedCollections.size)
        }

    @Test
    fun `purge deletes only documents at or before the confirmation cutoff`() =
        runTest {
            fun doc(updatedAt: Long?): Pair<DocumentSnapshot, com.google.firebase.firestore.DocumentReference> {
                val ref = mockk<com.google.firebase.firestore.DocumentReference>(relaxed = true)
                val doc = mockk<DocumentSnapshot>(relaxed = true)
                every { doc.getLong("updated_at") } returns updatedAt
                every { doc.reference } returns ref
                return doc to ref
            }
            val (oldDoc, oldRef) = doc(100L)
            val (newDoc, _) = doc(2_000L)
            val (noTimestampDoc, _) = doc(null)
            val snapshot = mockk<QuerySnapshot>(relaxed = true)
            every { snapshot.documents } returns listOf(oldDoc, newDoc, noTimestampDoc)
            val deletedRefs = mutableListOf<com.google.firebase.firestore.DocumentReference>()
            val batch = mockk<WriteBatch>(relaxed = true)
            every { batch.delete(any()) } answers {
                deletedRefs += firstArg<com.google.firebase.firestore.DocumentReference>()
                batch
            }
            every { batch.commit() } returns Tasks.forResult<Void>(null)
            val query = mockk<Query>(relaxed = true)
            every { query.get(Source.SERVER) } returns Tasks.forResult(snapshot)
            val collection = mockk<CollectionReference>(relaxed = true)
            every { collection.limit(any()) } returns query
            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            every { firestore.collection(any()) } returns collection
            every { firestore.batch() } returns batch
            val dataSource =
                createTestFirestoreDataSource(
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    externalScope = TestScope(UnconfinedTestDispatcher()),
                )

            val result = dataSource.deleteAllMemoriesFromCloud(cutoffMillis = 1_000L)

            assertTrue(result.isSuccess)
            // Only the pre-confirmation document is deleted; the post-cutoff and
            // timestamp-less documents survive (ENC-632).
            assertEquals(listOf(oldRef), deletedRefs)
        }

    @Test
    fun `deleteAllMediaFromCloud preserves DOCUMENTS folders in studio_albums`() =
        runTest {
            val mediaAlbum = docWith(updatedAt = 100L, strings = mapOf("segment" to "MEDIA"))
            val legacyAlbum = docWith(updatedAt = 100L, strings = emptyMap())
            val docsFolder = docWith(updatedAt = 100L, strings = mapOf("segment" to "DOCUMENTS"))
            val mediaItem = docWith(updatedAt = 100L, strings = emptyMap())
            val (firestore, deletedRefs) =
                firestoreWithCollections(
                    mapOf(
                        "users/alice/studio_gallery" to listOf(mediaItem.first),
                        "users/alice/studio_albums" to listOf(mediaAlbum.first, legacyAlbum.first, docsFolder.first),
                    ),
                )
            val dataSource =
                createTestFirestoreDataSource(
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    externalScope = TestScope(UnconfinedTestDispatcher()),
                )

            val result = dataSource.deleteAllMediaFromCloud(cutoffMillis = 1_000L)

            assertTrue(result.isSuccess)
            assertEquals(listOf(mediaItem.second, mediaAlbum.second, legacyAlbum.second), deletedRefs)
        }

    @Test
    fun `deleteAllArtifactsFromCloud preserves CAC documents`() =
        runTest {
            val docgen = docWith(updatedAt = 100L, strings = mapOf("source_kind" to "DOCGEN"))
            val legacyDoc = docWith(updatedAt = 100L, strings = emptyMap())
            val cacStandalone = docWith(updatedAt = 100L, strings = mapOf("source_kind" to "CAC"))
            val cacWithChat = docWith(updatedAt = 100L, strings = mapOf("source_kind" to "CAC", "chat_id" to "chat-1"))
            val (firestore, deletedRefs) =
                firestoreWithCollections(
                    mapOf(
                        "users/alice/documents" to listOf(docgen.first, legacyDoc.first, cacStandalone.first, cacWithChat.first),
                    ),
                )
            val dataSource =
                createTestFirestoreDataSource(
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    externalScope = TestScope(UnconfinedTestDispatcher()),
                )

            val result = dataSource.deleteAllArtifactsFromCloud(cutoffMillis = 1_000L)

            assertTrue(result.isSuccess)
            assertEquals(listOf(docgen.second, legacyDoc.second), deletedRefs)
        }

    @Test
    fun `deleteAllChatsFromCloud preserves standalone CAC documents without chat_id`() =
        runTest {
            val docgen = docWith(updatedAt = 100L, strings = mapOf("source_kind" to "DOCGEN"))
            val legacyDoc = docWith(updatedAt = 100L, strings = emptyMap())
            val cacStandalone = docWith(updatedAt = 100L, strings = mapOf("source_kind" to "CAC"))
            val cacWithChat = docWith(updatedAt = 100L, strings = mapOf("source_kind" to "CAC", "chat_id" to "chat-1"))
            val (firestore, deletedRefs) =
                firestoreWithCollections(
                    mapOf(
                        "users/alice/documents" to listOf(docgen.first, legacyDoc.first, cacStandalone.first, cacWithChat.first),
                    ),
                )
            val dataSource =
                createTestFirestoreDataSource(
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    externalScope = TestScope(UnconfinedTestDispatcher()),
                )

            val result = dataSource.deleteAllChatsFromCloud(cutoffMillis = 1_000L)

            assertTrue(result.isSuccess)
            assertEquals(listOf(docgen.second, legacyDoc.second, cacWithChat.second), deletedRefs)
        }

    private fun docWith(
        updatedAt: Long?,
        strings: Map<String, String>,
    ): Pair<DocumentSnapshot, com.google.firebase.firestore.DocumentReference> {
        val ref = mockk<com.google.firebase.firestore.DocumentReference>(relaxed = true)
        val doc = mockk<DocumentSnapshot>(relaxed = true)
        every { doc.getLong("updated_at") } returns updatedAt
        every { doc.getString(any()) } answers { strings[firstArg<String>()] }
        every { doc.reference } returns ref
        return doc to ref
    }

    private fun firestoreWithCollections(
        docsByPath: Map<String, List<DocumentSnapshot>>,
    ): Pair<FirebaseFirestore, MutableList<com.google.firebase.firestore.DocumentReference>> {
        val deletedRefs = mutableListOf<com.google.firebase.firestore.DocumentReference>()
        val batch = mockk<WriteBatch>(relaxed = true)
        every { batch.delete(any()) } answers {
            deletedRefs += firstArg<com.google.firebase.firestore.DocumentReference>()
            batch
        }
        every { batch.commit() } returns Tasks.forResult<Void>(null)
        val firestore = mockk<FirebaseFirestore>(relaxed = true)
        every { firestore.batch() } returns batch
        every { firestore.collection(any()) } answers {
            val path = firstArg<String>()
            val snapshot = mockk<QuerySnapshot>(relaxed = true)
            every { snapshot.documents } returns docsByPath[path].orEmpty()
            val query = mockk<Query>(relaxed = true)
            every { query.get(Source.SERVER) } returns Tasks.forResult(snapshot)
            mockk<CollectionReference>(relaxed = true).apply {
                every { limit(any()) } returns query
            }
        }
        return firestore to deletedRefs
    }
}
