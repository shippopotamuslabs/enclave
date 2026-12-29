@file:Suppress("ForbiddenMockKInTests")

// MockK used only for FirebaseFirestore DocumentSnapshot, which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.sync

import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseExtension
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseTest
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers.LibraryItemStateSyncHandler
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.repository.LibraryItemStateRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.RecordingCloudSyncTrigger
import com.browntowndev.enclave.core.infrastructure.data.repository.testSensitiveSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class, InMemoryEnclaveDatabaseExtension::class)
@Tag("slow")
class LibraryItemStateSyncTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var database: EnclaveDatabase
    private val localEncryption = FakeLocalDataEncryptionService()
    private val healer = testSensitiveSelfHealer(localEncryption, FakeLoggingPort())
    private lateinit var repository: LibraryItemStateRepositoryImpl

    @BeforeEach
    fun setup() {
        database = currentInMemoryEnclaveDatabase()
        repository =
            LibraryItemStateRepositoryImpl(
                libraryItemStateDao = database.libraryItemStateDao(),
                healer = healer,
                syncTrigger = RecordingCloudSyncTrigger(),
            )
    }

    @Test
    fun `save then get round trips plaintext while storage stays encrypted`() =
        runTest {
            val saved =
                repository.saveState(
                    LibraryItemState(itemId = "html-1", stateJson = "{\"count\":3}", updatedAtMillis = 200L),
                )

            assertTrue(saved)
            val stored = requireNotNull(database.libraryItemStateDao().getStateByItemId("html-1"))
            assertNotEquals("{\"count\":3}", stored.stateJson)
            assertEquals("{\"count\":3}", requireNotNull(repository.getState("html-1")).stateJson)
            assertEquals(200L, requireNotNull(repository.getState("html-1")).updatedAtMillis)
        }

    @Test
    fun `older saves lose and equal-timestamp later saves win`() =
        runTest {
            repository.saveState(LibraryItemState(itemId = "html-1", stateJson = "{\"v\":2}", updatedAtMillis = 200L))

            assertFalse(repository.saveState(LibraryItemState(itemId = "html-1", stateJson = "{\"v\":1}", updatedAtMillis = 100L)))
            assertTrue(repository.saveState(LibraryItemState(itemId = "html-1", stateJson = "{\"v\":3}", updatedAtMillis = 200L)))
            assertEquals("{\"v\":3}", requireNotNull(repository.getState("html-1")).stateJson)
        }

    @Test
    fun `state survives item content regeneration and dies on item delete`() =
        runTest {
            val stateDao = database.libraryItemStateDao()
            database.libraryItemDao().insertItem(
                SensitiveEntityFieldEncryptors.encrypt(sampleItemEntity(localUri = "file:///v1.html"), healer),
            )
            repository.saveState(LibraryItemState(itemId = "html-1", stateJson = "{\"count\":1}", updatedAtMillis = 100L))

            database.libraryItemDao().insertItem(
                SensitiveEntityFieldEncryptors.encrypt(sampleItemEntity(localUri = "file:///v2.html"), healer),
            )

            assertEquals("{\"count\":1}", requireNotNull(repository.getState("html-1")).stateJson)

            repository.deleteStatesForItems(listOf("html-1"))

            assertNull(repository.getState("html-1"))
            val tombstone = requireNotNull(stateDao.getStateIncludingDeleted("html-1"))
            assertEquals(1, tombstone.deleted)
            assertTrue(tombstone.updatedAt > 100L, "tombstone carries the delete-time timestamp")
        }

    @Test
    fun `handler round trips state through Firestore fields and merges last write wins`() =
        runTest {
            repository.saveState(LibraryItemState(itemId = "html-1", stateJson = "{\"count\":7}", updatedAtMillis = 200L))
            val ctx =
                testSyncContext(
                    daos = testFirestoreSyncDaos(libraryItemStateDao = database.libraryItemStateDao()),
                    localEncryption = localEncryption,
                )
            val handler = LibraryItemStateSyncHandler(ctx)

            handler.claimPending()
            val claimed = handler.getClaimedForSync()
            assertEquals(1, claimed.size)
            val payload = handler.toFirestore(claimed.single())
            assertNotEquals("{\"count\":7}", payload["state_json"])

            val decoded = requireNotNull(handler.fromFirestore(snapshotFor(id = "html-1", data = payload)))
            assertEquals("{\"count\":7}", SensitiveEntityFieldEncryptors.decrypt(decoded, healer, null).stateJson)
            assertEquals(200L, decoded.updatedAt)

            // Older incoming loses; newer incoming wins and clears the pending flag.
            val olderPayload =
                payload.toMutableMap().apply { this["updated_at"] = 100L }
            val older = requireNotNull(handler.fromFirestore(snapshotFor(id = "html-1", data = olderPayload)))
            handler.upsertLocal(older, snapshotFor(id = "html-1", data = olderPayload), overwrite = false)
            assertEquals(200L, requireNotNull(repository.getState("html-1")).updatedAtMillis)

            val newerPayload =
                mapOf<String, Any?>(
                    "state_json" to payload["state_json"],
                    "updated_at" to 300L,
                    "deleted" to false,
                )
            val newer = requireNotNull(handler.fromFirestore(snapshotFor(id = "html-1", data = newerPayload)))
            handler.upsertLocal(newer, snapshotFor(id = "html-1", data = newerPayload), overwrite = false)
            assertEquals(300L, requireNotNull(repository.getState("html-1")).updatedAtMillis)
        }

    @Test
    fun `markSynced does not clear pending for an edit saved during upload`() =
        runTest {
            repository.saveState(LibraryItemState(itemId = "html-1", stateJson = "{\"v\":1}", updatedAtMillis = 100L))
            val ctx =
                testSyncContext(
                    daos = testFirestoreSyncDaos(libraryItemStateDao = database.libraryItemStateDao()),
                    localEncryption = localEncryption,
                )
            val handler = LibraryItemStateSyncHandler(ctx)
            handler.claimPending()
            val claimed = handler.getClaimedForSync()

            repository.saveState(LibraryItemState(itemId = "html-1", stateJson = "{\"v\":2}", updatedAtMillis = 400L))
            handler.markSynced(claimed)

            val stored = requireNotNull(database.libraryItemStateDao().getStateByItemId("html-1"))
            assertEquals(1, stored.pendingSync)
            assertEquals("{\"v\":2}", requireNotNull(repository.getState("html-1")).stateJson)
        }

    private fun sampleItemEntity(localUri: String): LibraryItemEntity =
        LibraryItemEntity(
            id = "html-1",
            title = "Living Doc",
            mimeType = "text/html",
            segment = "DOCUMENTS",
            sourceKind = "CAC",
            syncStatus = "UPLOADED",
            localUri = localUri,
            isInteractiveHtml = true,
            updatedAt = 100L,
        )

    private fun snapshotFor(
        id: String,
        data: Map<String, Any?>,
    ): DocumentSnapshot {
        val collectionRef = mockk<CollectionReference>(relaxed = true)
        every { collectionRef.id } returns "library_item_states"
        val docRef = mockk<DocumentReference>(relaxed = true)
        every { docRef.parent } returns collectionRef
        return mockk<DocumentSnapshot>(relaxed = true) {
            every { this@mockk.id } returns id
            every { reference } returns docRef
            every { contains(any<String>()) } answers { data.containsKey(firstArg()) }
            every { getString(any()) } answers { data[firstArg<String>()] as? String }
            every { getLong(any()) } answers { data[firstArg<String>()] as? Long }
            every { getBoolean(any()) } answers { data[firstArg<String>()] as? Boolean }
            every { getBlob(any()) } returns null
        }
    }
}
