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
    private lateinit var dao: StudioMediaDao

    @BeforeEach
    fun setup() {
        database =
            currentInMemoryEnclaveDatabase()
        dao = database.studioMediaDao()
    }

    @Test
    fun `inserting media with invalid albumId throws constraint exception`() =
        runTest {
            // Bundled driver surfaces FK failures as SQLException; Room's
            // Android wrapper discards the message on plain JVM (ENC-460).
            assertThrows<SQLException> {
                val media =
                    StudioMediaEntity(
                        id = "media-1",
                        prompt = "prompt",
                        mediaUri = "uri",
                        mediaType = "IMAGE",
                        albumId = "non-existent-album",
                    )
                dao.insertMedia(media)
            }
            assertNull(dao.getMediaById("media-1"))
        }

    @Test
    fun `inserting media with default albumId throws constraint exception`() =
        runTest {
            assertThrows<SQLException> {
                val media =
                    StudioMediaEntity(
                        id = "media-1",
                        prompt = "prompt",
                        mediaUri = "uri",
                        mediaType = "IMAGE",
                        albumId = "default",
                    )
                dao.insertMedia(media)
            }
            assertNull(dao.getMediaById("media-1"))
        }

    @Test
    fun `inserting media with null albumId succeeds`() =
        runTest {
            val media =
                StudioMediaEntity(
                    id = "media-1",
                    prompt = "prompt",
                    mediaUri = "uri",
                    mediaType = "IMAGE",
                    albumId = null,
                )
            dao.insertMedia(media)

            val retrieved = dao.getMediaById("media-1")
            assertNotNull(retrieved)
            assertNull(retrieved?.albumId)
        }

    @Test
    fun `updating media album to null succeeds`() =
        runTest {
            val albumId = "album-1"
            database.studioAlbumDao().insertAlbum(StudioAlbumEntity(id = albumId, name = "Album 1"))

            val media =
                StudioMediaEntity(
                    id = "media-1",
                    prompt = "prompt",
                    mediaUri = "uri",
                    mediaType = "IMAGE",
                    albumId = albumId,
                )
            dao.insertMedia(media)

            dao.updateMediaAlbum(listOf("media-1"), null)

            val retrieved = dao.getMediaById("media-1")
            assertNull(retrieved?.albumId)
        }
}
