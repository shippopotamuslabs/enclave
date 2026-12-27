package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseExtension
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseTest
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.security.CryptoManagerImpl
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptionLockedException
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.EncryptedMediaFileFormat
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Translated from MockK to hand-written fakes (ENC-28): recording DAO
 * fakes, a recording sync trigger, the real [ActiveStudioGenerationPersistence]
 * over an in-memory DataStore, and the Robolectric application context (its
 * cache/files dirs are real writable directories). Incidental cleanup DAO /
 * read-repair applier are the real implementations over an in-memory Room
 * database.
 */
@ExtendWith(RobolectricExtension::class, InMemoryEnclaveDatabaseExtension::class)
@Tag("slow")
class StudioRepositoryImplTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var database: EnclaveDatabase
    private val callLog = mutableListOf<String>()
    private val libraryItemDao = FakeLibraryItemDao(callLog)
    private val libraryItemMutationDao = FakeLibraryItemMutationDao(callLog)
    private val libraryItemSyncDao = FakeLibraryItemSyncDao()
    private val libraryFolderDao = FakeLibraryFolderDao(callLog)
    private lateinit var syncTrigger: RecordingCloudSyncTrigger
    private val transactionProvider = FakeTransactionProvider()
    private lateinit var context: Context

    private lateinit var cacheDir: File
    private lateinit var filesDir: File
    private val healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService(), FakeLoggingPort())
    private lateinit var activeGenerationPersistence: ActiveStudioGenerationPersistence
    private lateinit var repository: StudioRepositoryImpl

    private fun unlockedStore(): EncryptedMediaFileStore {
        val cryptoManager = CryptoManagerImpl()
        cryptoManager.cacheDek(cryptoManager.generateDek()).getOrThrow()
        return EncryptedMediaFileStore(cryptoManager)
    }

    private fun lockedStore(): EncryptedMediaFileStore = EncryptedMediaFileStore(CryptoManagerImpl().apply { clearKey() })

    @BeforeEach
    fun setup() {
        syncTrigger = RecordingCloudSyncTrigger()
        database = currentInMemoryEnclaveDatabase()
        context = ApplicationProvider.getApplicationContext()
        cacheDir = context.cacheDir
        filesDir = context.filesDir
        activeGenerationPersistence = ActiveStudioGenerationPersistence(InMemoryPreferencesDataStore())

        repository =
            StudioRepositoryImpl(
                libraryItemDao = libraryItemDao,
                libraryItemMutationDao = libraryItemMutationDao,
                libraryItemSyncDao = libraryItemSyncDao,
                libraryFolderDao = libraryFolderDao,
                transactionProvider = transactionProvider,
                cleanupDao = database.cleanupDao(),
                syncTrigger = syncTrigger,
                healer = healer,
                readRepairApplier = database.realReadRepairApplier(),
                activeGenerationPersistence = activeGenerationPersistence,
                mediaStore = unlockedStore(),
                context = context,
            )
    }

    @Test
    fun `cacheEphemeralMedia saves bytes to cache subfolder`() =
        runTest {
            val bytes = "test data".toByteArray()
            // Robolectric sandbox dirs are shared across this class's tests, so
            // assert on the one new file rather than the folder's total contents.
            val ephemeralDir = File(cacheDir, "studio_ephemeral")
            val before = ephemeralDir.listFiles()?.toSet() ?: emptySet()
            val uriString = repository.cacheEphemeralMedia(bytes, "IMAGE")

            assertTrue(ephemeralDir.exists())
            val newFiles = (ephemeralDir.listFiles()?.toSet() ?: emptySet()) - before
            assertEquals(1, newFiles.size)
            val written = newFiles.single()
            assertTrue(written.name.endsWith(".png"))
            assertTrue(EncryptedMediaFileFormat.isEncrypted(written.readBytes()))
            assertEquals("test data", repository.readMediaBytes("file://${written.absolutePath}")?.decodeToString())
            assertTrue(uriString.contains("studio_ephemeral"))
        }

    @Test
    fun `clearEphemeralCache deletes cache subfolder`() =
        runTest {
            val ephemeralDir = File(cacheDir, "studio_ephemeral")
            ephemeralDir.mkdirs()
            File(ephemeralDir, "test.jpg").writeText("data")

            repository.clearEphemeralCache()

            assertFalse(ephemeralDir.exists())
        }

    @Test
    fun `active generation is observable until cleared`() =
        runTest {
            val activeGeneration =
                ActiveStudioGeneration(
                    id = "gen-1",
                    prompt = "in progress",
                    mediaType = MediaCapability.IMAGE,
                    settings = ImageGenerationSettings(),
                )

            repository.observeActiveGeneration().test {
                assertNull(awaitItem())

                assertTrue(repository.reportActiveGeneration(activeGeneration))
                assertEquals(activeGeneration, awaitItem())

                assertFalse(repository.reportActiveGeneration(activeGeneration.copy(prompt = "second")))
                expectNoEvents()

                repository.clearActiveGeneration()
                assertNull(awaitItem())
            }
        }

    @Test
    fun `clearActiveGenerationIfOwned only clears matching generation`() =
        runTest {
            val first =
                ActiveStudioGeneration(
                    id = "gen-1",
                    prompt = "first",
                    mediaType = MediaCapability.IMAGE,
                    settings = ImageGenerationSettings(),
                )
            val second =
                ActiveStudioGeneration(
                    id = "gen-2",
                    prompt = "second",
                    mediaType = MediaCapability.IMAGE,
                    settings = ImageGenerationSettings(),
                )

            assertTrue(repository.reportActiveGeneration(first))
            assertFalse(repository.clearActiveGenerationIfOwned("gen-2"))
            assertTrue(repository.hasActiveGeneration())
            assertTrue(repository.clearActiveGenerationIfOwned("gen-1"))
            assertFalse(repository.hasActiveGeneration())

            assertTrue(repository.reportActiveGeneration(second))
            assertTrue(repository.clearActiveGenerationIfOwned("gen-2"))
        }

    @Test
    fun `reconcilePersistedActiveGeneration clears stale claim without surfacing error`() =
        runTest {
            val staleGeneration =
                ActiveStudioGeneration(
                    id = "gen-stale",
                    prompt = "orphaned",
                    mediaType = MediaCapability.IMAGE,
                    settings = ImageGenerationSettings(),
                )
            activeGenerationPersistence.persist(staleGeneration)

            repository.reconcilePersistedActiveGeneration()

            assertNull(activeGenerationPersistence.load())
            repository.observeGenerationError().test {
                assertNull(awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `clearEphemeralCache refuses while generation active`() =
        runTest {
            repository.reportActiveGeneration(
                ActiveStudioGeneration(
                    id = "gen-1",
                    prompt = "busy",
                    mediaType = MediaCapability.IMAGE,
                    settings = ImageGenerationSettings(),
                ),
            )

            val error =
                runCatching {
                    repository.clearEphemeralCache()
                }.exceptionOrNull()

            assertTrue(error is IllegalStateException)
        }

    @Test
    fun `saveMedia moves file from cache to files dir when uri is in cache`() =
        runTest {
            val ephemeralDir = File(cacheDir, "studio_ephemeral")
            ephemeralDir.mkdirs()
            val sourceFile = File(ephemeralDir, "test.jpg")
            sourceFile.writeText("image data")
            val cacheUri = "file://${sourceFile.absolutePath}"

            libraryItemDao.getItemByIdOverride =
                LibraryItemEntity(
                    id = "uuid-1",
                    title = "PCENC:v1:aes-gcm:prompt",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = "PCENC:v1:aes-gcm:file://${File(filesDir, "test.jpg").absolutePath}",
                    prompt = "PCENC:v1:aes-gcm:prompt",
                    mediaType = "IMAGE",
                    createdAt = 1L,
                    folderId = "123",
                )

            val resultAsset = repository.saveMedia(cacheUri, "prompt", "IMAGE", albumId = "123")

            // Verify file was copied to filesDir
            val destinationFile = File(filesDir, "test.jpg")
            assertTrue(destinationFile.exists())
            assertTrue(EncryptedMediaFileFormat.isEncrypted(destinationFile.readBytes()))
            assertEquals(
                "image data",
                repository.readMediaBytes("file://${destinationFile.absolutePath}")?.decodeToString(),
            )

            // Verify source file was deleted (cleanup logic)
            assertFalse(sourceFile.exists())

            // Verify DAO insertion
            val inserted = libraryItemDao.insertCalls.single()
            assertEquals("PCENC:v1:aes-gcm:prompt", inserted.prompt)
            assertEquals("PCENC:v1:aes-gcm:file://${destinationFile.absolutePath}", inserted.localUri)
            assertEquals("123", inserted.folderId)
            assertEquals("file://${destinationFile.absolutePath}", resultAsset.localUri)
            assertEquals("uuid-1", resultAsset.id)
        }

    @Test
    fun `saveMedia with bytes saves directly to files dir`() =
        runTest {
            val bytes = "new image".toByteArray()

            libraryItemDao.getItemByIdOverride =
                LibraryItemEntity(
                    id = "uuid-2",
                    title = "PCENC:v1:aes-gcm:new prompt",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = "PCENC:v1:aes-gcm:file://${File(filesDir, "test.jpg").absolutePath}",
                    prompt = "PCENC:v1:aes-gcm:new prompt",
                    mediaType = "IMAGE",
                    createdAt = 1L,
                    folderId = null,
                )

            val before = filesDir.listFiles()?.toSet() ?: emptySet()
            val resultAsset = repository.saveMedia(bytes, "new prompt", "IMAGE", albumId = null)

            // Exactly one new file appears in filesDir (sandbox dirs are shared across tests).
            val newFiles = (filesDir.listFiles()?.toSet() ?: emptySet()) - before
            assertEquals(1, newFiles.size)
            val written = newFiles.single()
            assertTrue(EncryptedMediaFileFormat.isEncrypted(written.readBytes()))
            assertEquals("new image", repository.readMediaBytes("file://${written.absolutePath}")?.decodeToString())

            val inserted = libraryItemDao.insertCalls.single()
            assertEquals("PCENC:v1:aes-gcm:new prompt", inserted.prompt)
            assertEquals(null, inserted.folderId)
            assertEquals("uuid-2", resultAsset.id)
        }

    @Test
    fun `saveMedia stores prompt encrypted and returns plaintext domain model`() =
        runTest {
            val sourceFile = File(filesDir, "encrypted-test.jpg")
            sourceFile.writeText("image data")
            val localUri = "file://${sourceFile.absolutePath}"

            libraryItemDao.getItemByIdOverride =
                LibraryItemEntity(
                    id = "uuid-3",
                    title = "PCENC:v1:aes-gcm:private prompt",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = localUri,
                    prompt = "PCENC:v1:aes-gcm:private prompt",
                    mediaType = "IMAGE",
                    createdAt = 1L,
                    folderId = null,
                )

            val resultAsset = repository.saveMedia(localUri, "private prompt", "IMAGE", albumId = null)

            val inserted = libraryItemDao.insertCalls.single()
            assertEquals("PCENC:v1:aes-gcm:private prompt", inserted.prompt)
            assertEquals("PCENC:v1:aes-gcm:$localUri", inserted.localUri)
            assertEquals("private prompt", resultAsset.prompt)
        }

    @Test
    fun `getMediaPendingDownload returns only uploaded rows missing a local file`() =
        runTest {
            val localFile = File(filesDir, "present.jpg")
            localFile.writeText("bytes")

            libraryItemSyncDao.uploadedEntities =
                listOf(
                    // Synced down on a fresh device: localUri points at the remote URL, no local file.
                    LibraryItemEntity(
                        id = "remote-only",
                        title = "PCENC:v1:aes-gcm:p",
                        mimeType = "image/png",
                        segment = "MEDIA",
                        sourceKind = "STUDIO_MEDIA",
                        localUri = "PCENC:v1:aes-gcm:https://storage/users/u/media/remote-only",
                        prompt = "PCENC:v1:aes-gcm:p",
                        mediaType = "IMAGE",
                        remoteUrl = "PCENC:v1:aes-gcm:https://storage/users/u/media/remote-only",
                        syncStatus = "UPLOADED",
                    ),
                    // Source device: bytes already present locally, must be skipped.
                    LibraryItemEntity(
                        id = "has-local",
                        title = "PCENC:v1:aes-gcm:p",
                        mimeType = "image/png",
                        segment = "MEDIA",
                        sourceKind = "STUDIO_MEDIA",
                        localUri = "PCENC:v1:aes-gcm:file://${localFile.absolutePath}",
                        prompt = "PCENC:v1:aes-gcm:p",
                        mediaType = "IMAGE",
                        remoteUrl = "PCENC:v1:aes-gcm:https://storage/users/u/media/has-local",
                        syncStatus = "UPLOADED",
                    ),
                    // Never uploaded (no remote URL): nothing to download.
                    LibraryItemEntity(
                        id = "no-remote",
                        title = "PCENC:v1:aes-gcm:p",
                        mimeType = "image/png",
                        segment = "MEDIA",
                        sourceKind = "STUDIO_MEDIA",
                        localUri = "PCENC:v1:aes-gcm:https://storage/users/u/media/no-remote",
                        prompt = "PCENC:v1:aes-gcm:p",
                        mediaType = "IMAGE",
                        remoteUrl = null,
                        syncStatus = "UPLOADED",
                    ),
                )

            val pending = repository.getMediaPendingDownload()

            assertEquals(listOf("remote-only"), pending.map { it.id })
        }

    @Test
    fun `materializeDownloadedMedia writes bytes locally and repoints the row without re-uploading`() =
        runTest {
            val bytes = "decrypted image".toByteArray()
            libraryItemDao.getItemByIdOverride =
                LibraryItemEntity(
                    id = "media-1",
                    title = "PCENC:v1:aes-gcm:p",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = "PCENC:v1:aes-gcm:https://storage/users/u/media/media-1",
                    prompt = "PCENC:v1:aes-gcm:p",
                    mediaType = "IMAGE",
                    remoteUrl = "PCENC:v1:aes-gcm:https://storage/users/u/media/media-1",
                    syncStatus = "UPLOADED",
                    pendingSync = 0,
                )

            repository.materializeDownloadedMedia("media-1", bytes)

            val written = File(filesDir, "studio_synced_media-1.png")
            assertTrue(written.exists())
            assertTrue(EncryptedMediaFileFormat.isEncrypted(written.readBytes()))
            assertEquals("decrypted image", repository.readMediaBytes("file://${written.absolutePath}")?.decodeToString())

            val inserted = libraryItemDao.insertCalls.single()
            assertEquals("media-1", inserted.id)
            assertEquals("PCENC:v1:aes-gcm:file://${written.absolutePath}", inserted.localUri)
            assertEquals("UPLOADED", inserted.syncStatus)
            assertEquals(0, inserted.pendingSync)
        }

    @Test
    fun `renameAlbum trims name and updates album row`() =
        runTest {
            libraryFolderDao.entities["42"] =
                LibraryFolderEntity(id = "42", name = "PCENC:v1:aes-gcm:Old", segment = "MEDIA", pendingSync = 0)
            repository.renameAlbum("42", "  Sunrise  ")

            val update = libraryFolderDao.updateNameCalls.single()
            assertEquals("42", update.first)
            assertEquals("PCENC:v1:aes-gcm:Sunrise", update.second)
            assertEquals("PCENC:v1:aes-gcm:Sunrise", libraryFolderDao.entities["42"]?.name)
            assertEquals(1, libraryFolderDao.entities["42"]?.pendingSync)
        }

    @Test
    fun `renameAlbum ignores blank names`() =
        runTest {
            libraryFolderDao.entities["42"] =
                LibraryFolderEntity(id = "42", name = "PCENC:v1:aes-gcm:Old", segment = "MEDIA", pendingSync = 0)
            repository.renameAlbum("42", "   ")

            assertTrue(libraryFolderDao.upsertCalls.isEmpty())
            assertTrue(libraryFolderDao.updateNameCalls.isEmpty())
        }

    @Test
    fun `deleteAlbum reassigns media to null before deleting album`() =
        runTest {
            repository.deleteAlbum("7")

            assertEquals(listOf("7"), libraryItemMutationDao.clearFolderCalls.map { it.first })
            assertEquals(listOf("7"), libraryFolderDao.softDeleteCalls.map { it.first })
            assertTrue(
                callLog.indexOf("clearFolderForItems") < callLog.indexOf("folderSoftDeleteById"),
                "media must be reassigned before the album row is deleted: $callLog",
            )
        }

    @Test
    fun `deleteMedia with UUID calls DAO`() =
        runTest {
            val uuid = "5a8277e4-dcc0-45d4-81ab-8fb1324c96c9"
            repository.deleteMedia(uuid)

            assertEquals(listOf(listOf(uuid)), libraryItemMutationDao.softDeleteByIdsCalls.map { it.first })
        }

    @Test
    fun `saveMedia maps 'default' albumId to null`() =
        runTest {
            libraryItemDao.getItemByIdOverride =
                LibraryItemEntity(
                    id = "uuid-1",
                    title = "PCENC:v1:aes-gcm:prompt",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = "PCENC:v1:aes-gcm:uri",
                    prompt = "PCENC:v1:aes-gcm:prompt",
                    mediaType = "IMAGE",
                    createdAt = 1L,
                    folderId = null,
                )

            repository.saveMedia("uri", "prompt", "IMAGE", albumId = DEFAULT_GALLERY_ALBUM_ID)

            assertEquals(null, libraryItemDao.insertCalls.single().folderId)
        }

    @Test
    fun `moveMediaToAlbum maps 'default' albumId to null`() =
        runTest {
            repository.moveMediaToAlbum(listOf("media-1"), DEFAULT_GALLERY_ALBUM_ID)

            val call = libraryItemMutationDao.updateFolderCalls.single()
            assertEquals(listOf("media-1"), call.first)
            assertEquals(null, call.second)
        }

    @Test
    fun `readMediaBytes migrates legacy plaintext file on first read`() =
        runTest {
            val legacy = File(filesDir, "studio_legacy_read.png")
            legacy.writeText("legacy image")

            assertEquals("legacy image", repository.readMediaBytes("file://${legacy.absolutePath}")?.decodeToString())
            assertTrue(EncryptedMediaFileFormat.isEncrypted(legacy.readBytes()))
            assertEquals("legacy image", repository.readMediaBytes("file://${legacy.absolutePath}")?.decodeToString())
        }

    @Test
    fun `readMediaBytes refuses legacy plaintext while locked`() {
        val legacy = File(filesDir, "studio_legacy_locked_read.png")
        legacy.writeText("legacy image")
        val lockedRepository = repositoryWithLockedStore()

        assertThrows(EncryptionLockedException::class.java) {
            runTest { lockedRepository.readMediaBytes("file://${legacy.absolutePath}") }
        }
        assertEquals("legacy image", legacy.readText())
    }

    @Test
    fun `saveMedia bytes fails closed while locked and writes no file`() {
        val before = filesDir.listFiles()?.toSet() ?: emptySet()
        val lockedRepository = repositoryWithLockedStore()

        assertThrows(EncryptionLockedException::class.java) {
            runTest {
                lockedRepository.saveMedia("locked image".toByteArray(), "prompt", "IMAGE", albumId = null)
            }
        }
        assertEquals(before, filesDir.listFiles()?.toSet() ?: emptySet<File>())
    }

    private fun repositoryWithLockedStore(): StudioRepositoryImpl =
        StudioRepositoryImpl(
            libraryItemDao = libraryItemDao,
            libraryItemMutationDao = libraryItemMutationDao,
            libraryItemSyncDao = libraryItemSyncDao,
            libraryFolderDao = libraryFolderDao,
            transactionProvider = transactionProvider,
            cleanupDao = database.cleanupDao(),
            syncTrigger = syncTrigger,
            healer = healer,
            readRepairApplier = database.realReadRepairApplier(),
            activeGenerationPersistence = activeGenerationPersistence,
            mediaStore = lockedStore(),
            context = context,
        )

    @Test
    fun `readMediaBytes reads content uri using content resolver`() =
        runTest {
            val uriString = "content://media/external/images/media/1"
            val bytes = "content data".toByteArray()
            val uri = Uri.parse(uriString)
            shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))

            val result = repository.readMediaBytes(uriString)

            assertNotNull(result)
            assertArrayEquals(bytes, result)
        }

    @Test
    fun `updateMedia preserves remoteUrl and syncStatus of an already-uploaded entity`() =
        runTest {
            val existingEntity =
                LibraryItemEntity(
                    id = "media-uploaded",
                    title = "original",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = "file:///data/files/photo.jpg",
                    prompt = "original",
                    mediaType = "IMAGE",
                    remoteUrl = "https://cdn.example.com/photo.jpg",
                    remotePreviewUrl = null,
                    syncStatus = "UPLOADED",
                    createdAt = 1_000L,
                    folderId = null,
                )
            libraryItemDao.entities[existingEntity.id] = existingEntity

            repository.updateMedia(
                com.browntowndev.enclave.application.port.repository.StudioMediaAsset(
                    id = "media-uploaded",
                    prompt = "updated prompt",
                    localUri = "file:///data/files/photo.jpg",
                    mediaType = "IMAGE",
                    createdAt = 1_000L,
                    albumId = null,
                ),
            )

            val inserted = libraryItemDao.insertCalls.single()
            assertEquals("PCENC:v1:aes-gcm:https://cdn.example.com/photo.jpg", inserted.remoteUrl)
            assertEquals("UPLOADED", inserted.syncStatus)
            assertEquals("PCENC:v1:aes-gcm:updated prompt", inserted.prompt)
            assertEquals("PCENC:v1:aes-gcm:file:///data/files/photo.jpg", inserted.localUri)
        }

    @Test
    fun `updateMedia uses PENDING_UPLOAD syncStatus when entity has never been uploaded`() =
        runTest {
            repository.updateMedia(
                com.browntowndev.enclave.application.port.repository.StudioMediaAsset(
                    id = "media-new",
                    prompt = "brand new",
                    localUri = "file:///data/files/new.jpg",
                    mediaType = "IMAGE",
                    createdAt = 2_000L,
                    albumId = null,
                ),
            )

            val inserted = libraryItemDao.insertCalls.single()
            assertEquals(null, inserted.remoteUrl)
            assertEquals("PENDING_UPLOAD", inserted.syncStatus)
        }

    @Test
    fun `updateMedia maps DEFAULT_GALLERY_ALBUM_ID to null albumId`() =
        runTest {
            repository.updateMedia(
                com.browntowndev.enclave.application.port.repository.StudioMediaAsset(
                    id = "media-1",
                    prompt = "test",
                    localUri = "file:///data/files/test.jpg",
                    mediaType = "IMAGE",
                    createdAt = 1_000L,
                    albumId = DEFAULT_GALLERY_ALBUM_ID,
                ),
            )

            assertEquals(null, libraryItemDao.insertCalls.single().folderId)
        }
}

private class FakeTransactionProvider : TransactionProviderPort {
    override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()
}
