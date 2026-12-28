package com.browntowndev.enclave.core.infrastructure.data.local

import android.database.SQLException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(InMemoryEnclaveDatabaseExtension::class)
class StudioMediaDaoTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var database: EnclaveDatabase
    private lateinit var dao: LibraryItemDao
    private lateinit var mutationDao: LibraryItemMutationDao

    @BeforeEach
    fun setup() {
        database =
            currentInMemoryEnclaveDatabase()
        dao = database.libraryItemDao()
        mutationDao = database.libraryItemMutationDao()
    }

    @Test
    fun `inserting media with invalid albumId throws constraint exception`() =
        runTest {
            // Bundled driver surfaces FK failures as SQLException; Room's
            // Android wrapper discards the message on plain JVM (ENC-460).
            assertThrows<SQLException> {
                val media =
                    LibraryItemEntity(
                        id = "media-1",
                        title = "prompt",
                        mimeType = "image/png",
                        segment = "MEDIA",
                        sourceKind = "STUDIO_MEDIA",
                        prompt = "prompt",
                        localUri = "uri",
                        mediaType = "IMAGE",
                        folderId = "non-existent-album",
                    )
                dao.insertItem(media)
            }
            assertNull(dao.getItemById("media-1"))
        }

    @Test
    fun `inserting media with default albumId throws constraint exception`() =
        runTest {
            assertThrows<SQLException> {
                val media =
                    LibraryItemEntity(
                        id = "media-1",
                        title = "prompt",
                        mimeType = "image/png",
                        segment = "MEDIA",
                        sourceKind = "STUDIO_MEDIA",
                        prompt = "prompt",
                        localUri = "uri",
                        mediaType = "IMAGE",
                        folderId = "default",
                    )
                dao.insertItem(media)
            }
            assertNull(dao.getItemById("media-1"))
        }

    @Test
    fun `inserting media with null albumId succeeds`() =
        runTest {
            val media =
                LibraryItemEntity(
                    id = "media-1",
                    title = "prompt",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    prompt = "prompt",
                    localUri = "uri",
                    mediaType = "IMAGE",
                    folderId = null,
                )
            dao.insertItem(media)

            val retrieved = dao.getItemById("media-1")
            assertNotNull(retrieved)
            assertNull(retrieved?.folderId)
        }

    @Test
    fun `updating media album to null succeeds`() =
        runTest {
            val albumId = "album-1"
            database.libraryFolderDao().upsertFolder(
                id = albumId,
                name = "Album 1",
                segment = "MEDIA",
                createdAt = 1L,
                updatedAt = 1L,
                pendingSync = 0,
                deleted = false,
            )

            val media =
                LibraryItemEntity(
                    id = "media-1",
                    title = "prompt",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    prompt = "prompt",
                    localUri = "uri",
                    mediaType = "IMAGE",
                    folderId = albumId,
                )
            dao.insertItem(media)

            mutationDao.updateFolderForItems(listOf("media-1"), null)

            val retrieved = dao.getItemById("media-1")
            assertNull(retrieved?.folderId)
        }
}
