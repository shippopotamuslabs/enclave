package com.browntowndev.enclave.core.infrastructure.data.local

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(InMemoryEnclaveDatabaseExtension::class)
class StudioAlbumDaoTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var database: EnclaveDatabase

    @BeforeEach
    fun setup() {
        database = currentInMemoryEnclaveDatabase()
    }

    @Test
    fun `upserting an existing album preserves media membership`() =
        runTest {
            val folderDao = database.libraryFolderDao()
            val itemDao = database.libraryItemDao()
            val albumId = "album-1"
            folderDao.insertFolder(
                LibraryFolderEntity(
                    id = albumId,
                    name = "Before",
                    segment = "MEDIA",
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            listOf("media-1", "media-2", "media-3").forEach { mediaId ->
                itemDao.insertItem(
                    LibraryItemEntity(
                        id = mediaId,
                        title = "prompt",
                        mimeType = "image/png",
                        segment = "MEDIA",
                        sourceKind = "STUDIO_MEDIA",
                        prompt = "prompt",
                        localUri = "uri-$mediaId",
                        mediaType = "IMAGE",
                        folderId = albumId,
                    ),
                )
            }

            // Rename path: local rename and remote sync upsert write the existing row
            // through the ON CONFLICT upsert under the same id (ENC-634).
            folderDao.upsertFolder(
                id = albumId,
                name = "After",
                segment = "MEDIA",
                createdAt = 1L,
                pendingSync = 1,
                updatedAt = 2L,
                deleted = false,
            )

            val folder = folderDao.getFolderById(albumId)
            assertEquals("After", folder?.name)
            listOf("media-1", "media-2", "media-3").forEach { mediaId ->
                assertEquals(albumId, itemDao.getItemById(mediaId)?.folderId)
            }
        }
}
