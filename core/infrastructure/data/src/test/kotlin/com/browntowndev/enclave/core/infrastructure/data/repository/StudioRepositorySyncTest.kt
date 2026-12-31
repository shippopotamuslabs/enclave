package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.core.infrastructure.data.FakeCleanupDao
import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.security.DeviceKeyCryptoManager
import com.browntowndev.enclave.core.infrastructure.data.security.SoftwareDeviceKeyProvider
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Translated from MockK to hand-written fakes (ENC-28): recording DAO
 * fakes capture the rows the repository writes, the recording sync trigger
 * counts its calls, and Context is the Robolectric application context
 * (StudioRepositoryImpl requires an android.content.Context constructor
 * argument; no hand-written fake Context exists and the test contract
 * forbids mocking Context, so Robolectric stays — ENC-452). Incidental
 * cleanup DAO / read-repair applier are the real implementations over the
 * map-backed fakes in `FakeEnclaveDatabase`.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class StudioRepositorySyncTest {
    private val libraryItemDao = FakeLibraryItemDao()
    private val libraryItemMutationDao = FakeLibraryItemMutationDao()
    private val libraryItemSyncDao = FakeLibraryItemSyncDao()
    private val libraryFolderDao = FakeLibraryFolderDao()
    private lateinit var syncTrigger: RecordingCloudSyncTrigger
    private val transactionProvider = FakeTransactionProvider()
    private lateinit var context: Context
    private val healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService())
    private lateinit var activeGenerationPersistence: ActiveStudioGenerationPersistence

    private lateinit var repository: StudioRepositoryImpl

    private fun unlockedStore(): EncryptedMediaFileStore =
        EncryptedMediaFileStore(DeviceKeyCryptoManager(SoftwareDeviceKeyProvider()))

    @BeforeEach
    fun setup() {
        syncTrigger = RecordingCloudSyncTrigger()
        context = ApplicationProvider.getApplicationContext()
        activeGenerationPersistence = ActiveStudioGenerationPersistence(InMemoryPreferencesDataStore())

        repository =
            StudioRepositoryImpl(
                persistence =
                    StudioPersistenceDeps(
                        libraryItemDao = libraryItemDao,
                        libraryItemMutationDao = libraryItemMutationDao,
                        libraryFolderDao = libraryFolderDao,
                        transactionProvider = transactionProvider,
                        cleanupDao = FakeCleanupDao(),
                        libraryItemStateDao = FakeEnclaveDatabase().libraryItemStateDao(),
                    ),
                support =
                    StudioSupportDeps(
                        syncTrigger = syncTrigger,
                        healer = healer,
                        readRepairApplier = FakeEnclaveDatabase().realReadRepairApplier(),
                        activeGenerationPersistence = activeGenerationPersistence,
                    ),
                media =
                    StudioMediaDeps(
                        mediaStore = unlockedStore(),
                        context = context,
                        ingestLibraryItem =
                            FakeEnclaveDatabase().testIngestLibraryItemUseCase(
                                previewPort = com.browntowndev.enclave.core.testing.FakeLibraryPreviewPort(),
                                syncTrigger = syncTrigger,
                                healer = healer,
                                itemDao = libraryItemDao,
                                mutationDao = libraryItemMutationDao,
                            ),
                    ),
            )
    }

    @Test
    fun `saveMedia sets pendingSync to 1 and triggers sync`() =
        runTest {
            libraryItemDao.getItemByIdOverride =
                LibraryItemEntity(
                    id = "id",
                    title = "PCENC:v1:aes-gcm:prompt",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = "PCENC:v1:aes-gcm:uri",
                    prompt = "PCENC:v1:aes-gcm:prompt",
                    mediaType = "IMAGE",
                    pendingSync = 1,
                )

            repository.saveMedia("uri", "prompt", "IMAGE", albumId = null)

            assertEquals(1, libraryItemDao.insertCalls.single().pendingSync)
            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    fun `createAlbum sets pendingSync to 1 and triggers sync`() =
        runTest {
            repository.createAlbum("New Album")

            assertEquals(1, libraryFolderDao.upsertCalls.single().pendingSync)
            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    fun `moveMediaToAlbum triggers sync`() =
        runTest {
            repository.moveMediaToAlbum(listOf("media-1"), "album-1")

            assertEquals(1, libraryItemMutationDao.updateFolderCalls.size)
            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    fun `deleteMedia triggers sync`() =
        runTest {
            repository.deleteMedia("media-1")

            assertEquals(listOf(listOf("media-1")), libraryItemMutationDao.softDeleteByIdsCalls.map { it.first })
            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    fun `deleteAlbum triggers sync`() =
        runTest {
            repository.deleteAlbum("album-1")

            assertEquals(1, syncTrigger.triggerCalls)
        }

    private class FakeTransactionProvider : TransactionProviderPort {
        override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()
    }
}
