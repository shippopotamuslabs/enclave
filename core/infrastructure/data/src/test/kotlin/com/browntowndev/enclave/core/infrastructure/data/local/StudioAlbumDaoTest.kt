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
            val albumDao = database.studioAlbumDao()
            val mediaDao = database.studioMediaDao()
            val albumId = "album-1"
            albumDao.insertAlbum(StudioAlbumEntity(id = albumId, name = "Before", updatedAt = 1L))
            listOf("media-1", "media-2", "media-3").forEach { mediaId ->
                mediaDao.insertMedia(
                    StudioMediaEntity(
                        id = mediaId,
                        prompt = "prompt",
                        mediaUri = "uri-$mediaId",
                        mediaType = "IMAGE",
                        albumId = albumId,
                    ),
                )
            }

            // Rename path: local rename and remote sync upsert write the existing row
            // through the ON CONFLICT upsert under the same id (ENC-634).
            albumDao.upsertAlbum(
                id = albumId,
                name = "After",
                pendingSync = 1,
                updatedAt = 2L,
                deleted = false,
            )

            val album = albumDao.getAlbumById(albumId)
            assertEquals("After", album?.name)
            listOf("media-1", "media-2", "media-3").forEach { mediaId ->
                assertEquals(albumId, mediaDao.getMediaById(mediaId)?.albumId)
            }
        }
}
