package com.browntowndev.enclave.core.infrastructure.data.local

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(InMemoryEnclaveDatabaseExtension::class)
class StudioMediaUploadDaoTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var database: EnclaveDatabase
    private lateinit var dao: LibraryItemDao
    private lateinit var mutationDao: LibraryItemMutationDao
    private lateinit var syncDao: LibraryItemSyncDao

    @BeforeEach
    fun setup() {
        database =
            currentInMemoryEnclaveDatabase()
        dao = database.libraryItemDao()
        mutationDao = database.libraryItemMutationDao()
        syncDao = database.libraryItemSyncDao()
    }

    private suspend fun insertAlbum(albumId: String) {
        database.libraryFolderDao().upsertFolder(
            id = albumId,
            name = "Test Album",
            segment = "MEDIA",
            createdAt = 1L,
            updatedAt = 1L,
            pendingSync = 0,
            deleted = false,
        )
    }

    private suspend fun insertMedia(
        id: String,
        albumId: String? = null,
    ): LibraryItemEntity {
        val entity =
            LibraryItemEntity(
                id = id,
                title = "sunset",
                mimeType = "image/jpeg",
                segment = "MEDIA",
                sourceKind = "STUDIO_MEDIA",
                prompt = "sunset",
                localUri = "file:///data/files/sunset.jpg",
                mediaType = "IMAGE",
                folderId = albumId,
                syncStatus = "PENDING_UPLOAD",
                pendingSync = 1,
                updatedAt = 1_000L,
                createdAt = 1_000L,
            )
        dao.insertItem(entity)
        return entity
    }

    // ──────────────────────────────────────────────────────────────
    // Bug proof: insertItem(REPLACE) clobbers concurrent folderId
    // ──────────────────────────────────────────────────────────────

    @Test
    fun `insertMedia REPLACE overwrites albumId set by concurrent updateMediaAlbum`() =
        runTest {
            // Given: entity inserted with folderId=null
            val staleEntity = insertMedia("m1") // folderId=null at fetch time

            // Concurrent album assignment (happens while upload is in progress)
            insertAlbum("album-42")
            mutationDao.updateFolderForItems(listOf("m1"), "album-42")

            // Old worker behavior: inserts stale copy after upload completes
            dao.insertItem(
                staleEntity.copy(
                    remoteUrl = "https://cdn.example.com/m1.jpg",
                    syncStatus = "UPLOADED",
                    pendingSync = 1,
                    updatedAt = 2_000L,
                ),
            )

            val result = dao.getItemById("m1")
            // Bug: folderId is null because REPLACE overwrote the concurrent update
            assertNull(result?.folderId, "albumId should be null (proving the race condition bug)")
        }

    // ──────────────────────────────────────────────────────────────
    // Fix proof: markUploaded preserves folderId from concurrent update
    // ──────────────────────────────────────────────────────────────

    @Test
    fun `markUploaded preserves albumId set by concurrent updateMediaAlbum`() =
        runTest {
            // Given: entity inserted with folderId=null
            insertMedia("m1")

            // Concurrent album assignment (happens while upload is in progress)
            insertAlbum("album-42")
            mutationDao.updateFolderForItems(listOf("m1"), "album-42")

            // Fixed worker behavior: targeted UPDATE preserves other fields
            syncDao.markUploaded("m1", "https://cdn.example.com/m1.jpg")

            val result = dao.getItemById("m1")
            assertEquals("album-42", result?.folderId)
            assertEquals("https://cdn.example.com/m1.jpg", result?.remoteUrl)
            assertEquals("UPLOADED", result?.syncStatus)
            assertEquals(1, result?.pendingSync)
        }

    @Test
    fun `markUploaded sets pendingSync to 1 for metadata sync`() =
        runTest {
            // pendingSync must be 1 so the sync system picks it up and sends remote_url to Firestore
            insertMedia("m1")

            syncDao.markUploaded("m1", "https://cdn.example.com/m1.jpg")

            val result = dao.getItemById("m1")
            assertEquals(1, result?.pendingSync)
        }

    @Test
    fun `markUploadFailed preserves albumId and does not change pendingSync`() =
        runTest {
            insertAlbum("album-99")
            insertMedia("m1")
            mutationDao.updateFolderForItems(listOf("m1"), "album-99")
            // Simulate sync system claiming this entity
            syncDao.claimPendingBySegmentAndSource("MEDIA", "STUDIO_MEDIA") // pendingSync: 1 → 2

            syncDao.markUploadFailed("m1")

            val result = dao.getItemById("m1")
            assertEquals("album-99", result?.folderId)
            assertEquals("FAILED", result?.syncStatus)
            // pendingSync untouched (still 2 so markSynced can still complete)
            assertEquals(2, result?.pendingSync)
        }
}
