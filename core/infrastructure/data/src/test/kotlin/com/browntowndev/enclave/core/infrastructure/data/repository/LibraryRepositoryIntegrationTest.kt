package com.browntowndev.enclave.core.infrastructure.data.repository

import app.cash.turbine.test
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseExtension
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseTest
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.messageDao
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceLockedException
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.application.port.repository.LibraryStateWriteRejectedException
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import com.browntowndev.enclave.domain.model.library.LibraryPinTarget
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.library.LibrarySyncState
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import kotlin.test.assertFailsWith

@ExtendWith(InMemoryEnclaveDatabaseExtension::class)
class LibraryRepositoryIntegrationTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var database: EnclaveDatabase
    private lateinit var encryption: AadEnforcingLocalEncryption
    private lateinit var healer: SensitivePersistenceSelfHealer
    private lateinit var recordedRepairs: MutableList<SensitiveRoomReadRepair>
    private lateinit var folderRepository: LibraryFolderRepositoryImpl
    private lateinit var itemRepository: LibraryItemRepositoryImpl
    private val previewPort = com.browntowndev.enclave.core.testing.FakeLibraryPreviewPort()
    private var nowMillis = 10_000L

    private val clock =
        object : Clock {
            override fun currentTimeMillis(): Long = nowMillis
        }

    @BeforeEach
    fun setup() {
        database = currentInMemoryEnclaveDatabase()
        encryption = AadEnforcingLocalEncryption()
        healer = SensitivePersistenceSelfHealer(encryption)
        recordedRepairs = mutableListOf()
        val repairSink =
            SensitiveRoomRepairSink { repairs ->
                recordedRepairs.addAll(repairs)
            }
        val syncTrigger = RecordingCloudSyncTrigger()
        folderRepository =
            LibraryFolderRepositoryImpl(
                libraryFolderDao = database.libraryFolderDao(),
                libraryItemMutationDao = database.libraryItemMutationDao(),
                transactionProvider = FakeTransactionProvider(),
                healer = healer,
                readRepairSink = repairSink,
                syncTrigger = syncTrigger,
                clock = clock,
            )
        itemRepository =
            LibraryItemRepositoryImpl(
                persistence =
                    LibraryItemPersistenceDeps(
                        libraryItemDao = database.libraryItemDao(),
                        libraryItemMutationDao = database.libraryItemMutationDao(),
                        libraryItemStateDao = database.libraryItemStateDao(),
                        transactionProvider = FakeTransactionProvider(),
                    ),
                support =
                    LibraryItemSupportDeps(
                        healer = healer,
                        readRepairSink = repairSink,
                        syncTrigger = syncTrigger,
                        clock = clock,
                        generateLibraryPreview =
                            com.browntowndev.enclave.application.usecase.library.GenerateLibraryPreviewUseCase(previewPort),
                        libraryItemStatePort =
                            LibraryItemStateRepositoryImpl(
                                libraryItemStateDao = database.libraryItemStateDao(),
                                healer = healer,
                                syncTrigger = syncTrigger,
                            ),
                    ),
            )
    }

    @Test
    fun upsertItem_generatesIngestPreview() =
        runTest {
            itemRepository.upsertItem(sampleItem("doc-preview", LibrarySegment.DOCUMENTS, LibrarySourceKind.DOCGEN))

            assertEquals(listOf("doc-preview"), previewPort.requests.map { request -> request.item.id })
        }


    @Test
    fun upsertItem_withState_writesItemAndStateTogether() =
        runTest {
            val stateRepository =
                LibraryItemStateRepositoryImpl(
                    libraryItemStateDao = database.libraryItemStateDao(),
                    healer = healer,
                    syncTrigger = RecordingCloudSyncTrigger(),
                )
            val item = sampleItem("doc-atomic", LibrarySegment.DOCUMENTS, LibrarySourceKind.CAC)
            val state = LibraryItemState("doc-atomic", """{"met":true}""", updatedAtMillis = 5_000L)

            itemRepository.upsertItem(item, state = state)

            assertNotNull(itemRepository.getItemById("doc-atomic"))
            assertEquals("""{"met":true}""", stateRepository.getState("doc-atomic")?.stateJson)
        }

    @Test
    fun upsertItem_withStaleState_rejectsAndWritesNothing() =
        runTest {
            val stateRepository =
                LibraryItemStateRepositoryImpl(
                    libraryItemStateDao = database.libraryItemStateDao(),
                    healer = healer,
                    syncTrigger = RecordingCloudSyncTrigger(),
                )
            itemRepository.upsertItem(sampleItem("doc-atomic-2", LibrarySegment.DOCUMENTS, LibrarySourceKind.CAC))
            stateRepository.saveState(LibraryItemState("doc-atomic-2", """{"met":"user-edit"}""", updatedAtMillis = 9_000L))

            val replacement = sampleItem("doc-atomic-2", LibrarySegment.DOCUMENTS, LibrarySourceKind.CAC)
                .copy(title = "Replacement Title")
            assertFailsWith<LibraryStateWriteRejectedException> {
                itemRepository.upsertItem(
                    replacement,
                    state = LibraryItemState("doc-atomic-2", """{"met":false}""", updatedAtMillis = 5_000L),
                )
            }

            assertEquals("Title doc-atomic-2", itemRepository.getItemById("doc-atomic-2")?.title)
            assertEquals("""{"met":"user-edit"}""", stateRepository.getState("doc-atomic-2")?.stateJson)
        }

    @Test
    fun folderRename_preservesChildItemFolderIdFk() =
        runTest {
            val folder = folderRepository.createFolder("Drafts", LibrarySegment.DOCUMENTS)
            itemRepository.upsertItem(sampleItem("doc-1", LibrarySegment.DOCUMENTS, LibrarySourceKind.DOCGEN, folderId = folder.id))

            nowMillis = 20_000L
            folderRepository.renameFolder(folder.id, "Final")

            val renamed = folderRepository.getFolderById(folder.id)
            assertEquals("Final", renamed?.name)
            assertEquals(folder.id, itemRepository.getItemById("doc-1")?.folderId)
        }

    @Test
    fun folderDelete_clearsFolderIdWithoutDeletingItems() =
        runTest {
            val folder = folderRepository.createFolder("Trips", LibrarySegment.MEDIA)
            itemRepository.upsertItem(sampleItem("m-1", LibrarySegment.MEDIA, LibrarySourceKind.STUDIO_MEDIA, folderId = folder.id))

            folderRepository.deleteFolder(folder.id)

            assertNull(folderRepository.getFolderById(folder.id))
            val item = itemRepository.getItemById("m-1")
            assertNotNull(item)
            assertNull(item?.folderId)
        }

    @Test
    fun itemCrud_supportsAllSourceKindsSessionHashLookupPinsAndOpenedTimestamp() =
        runTest {
            val cacItem =
                sampleItem(
                    id = "cac-1",
                    segment = LibrarySegment.DOCUMENTS,
                    sourceKind = LibrarySourceKind.CAC,
                    sessionId = "sess-42",
                    contentHash = "sha256-abc",
                )
            itemRepository.upsertItem(cacItem)
            itemRepository.upsertItem(sampleItem("m-1", LibrarySegment.MEDIA, LibrarySourceKind.STUDIO_MEDIA))

            assertEquals("cac-1", itemRepository.findBySessionAndContentHash("sess-42", "sha256-abc")?.id)
            assertNull(itemRepository.findBySessionAndContentHash("sess-42", "sha256-other"))

            itemRepository.setPinned("cac-1", LibraryPinTarget.LIBRARY, true)
            itemRepository.setPinned("cac-1", LibraryPinTarget.HISTORY, true)
            itemRepository.recordItemOpened("cac-1", 55_000L)

            val loaded = itemRepository.getItemById("cac-1")
            assertTrue(loaded?.pinnedInLibrary == true)
            assertTrue(loaded?.pinnedToHistory == true)
            assertEquals(55_000L, loaded?.lastOpenedAt)

            itemRepository.setPinned("cac-1", LibraryPinTarget.LIBRARY, false)
            assertFalse(itemRepository.getItemById("cac-1")?.pinnedInLibrary == true)
            assertTrue(itemRepository.getItemById("cac-1")?.pinnedToHistory == true)

            itemRepository.observeItems(LibrarySegment.DOCUMENTS).test {
                assertEquals(listOf("cac-1"), awaitItem().map { it.id })
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun legacyAadRows_decryptAndEmitRoomReadRepairsToNewAad() =
        runTest {
            val folderId = "legacy-album-1"
            database.libraryFolderDao().upsertFolder(
                id = folderId,
                name = encryption.encryptString("Vacation", AadContext("StudioAlbumEntity", "name", folderId).toBytes()),
                segment = "MEDIA",
                createdAt = 1_000L,
                updatedAt = 1_000L,
                pendingSync = 0,
                deleted = false,
            )
            val mediaId = "legacy-media-1"
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = mediaId,
                    title = encryption.encryptString("Sunset", AadContext("StudioMediaEntity", "prompt", mediaId).toBytes()),
                    mimeType = "image/png",
                    segment = "MEDIA",
                    folderId = folderId,
                    sourceKind = "STUDIO_MEDIA",
                    localUri = encryption.encryptString("file:///sunset.png", AadContext("StudioMediaEntity", "mediaUri", mediaId).toBytes()),
                    prompt = encryption.encryptString("Sunset", AadContext("StudioMediaEntity", "prompt", mediaId).toBytes()),
                    mediaType = "IMAGE",
                    createdAt = 1_000L,
                    modifiedAt = 1_000L,
                    updatedAt = 1_000L,
                    pendingSync = 0,
                ),
            )
            val docId = "legacy-doc-1"
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = docId,
                    title = encryption.encryptString("Plan", AadContext("DocumentEntity", "title", docId).toBytes()),
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    documentJson = encryption.encryptString("""{"blocks":[]}""", AadContext("DocumentEntity", "json", docId).toBytes()),
                    author = encryption.encryptString("Alice", AadContext("DocumentEntity", "author", docId).toBytes()),
                    createdAt = 1_000L,
                    modifiedAt = 1_000L,
                    updatedAt = 1_000L,
                    pendingSync = 0,
                ),
            )

            assertEquals("Vacation", folderRepository.getFolderById(folderId)?.name)
            val media = itemRepository.getItemById(mediaId)
            assertEquals("Sunset", media?.title)
            assertEquals("file:///sunset.png", media?.localUri)
            val doc = itemRepository.getItemById(docId)
            assertEquals("Plan", doc?.title)
            assertEquals("""{"blocks":[]}""", doc?.documentJson)
            assertEquals("Alice", doc?.author)

            assertTrue(recordedRepairs.any { it.ref.owner == "LibraryFolderEntity" && it.ref.field == "name" && it.entityId == folderId })
            assertTrue(recordedRepairs.any { it.ref.owner == "LibraryItemEntity" && it.ref.field == "localUri" && it.entityId == mediaId })
            assertTrue(recordedRepairs.any { it.ref.owner == "LibraryItemEntity" && it.ref.field == "documentJson" && it.entityId == docId })
            assertTrue(recordedRepairs.all { !it.markForSync }, "Expected legacy AAD repairs not to re-mark rows for sync")

            // Verify repaired envelopes now decrypt strictly under the new primary AAD.
            val repairedDocJson =
                recordedRepairs.first { it.ref.owner == "LibraryItemEntity" && it.ref.field == "documentJson" && it.entityId == docId }
            assertEquals(
                """{"blocks":[]}""",
                encryption.decryptString(
                    repairedDocJson.encryptedValue,
                    AadContext("LibraryItemEntity", "documentJson", docId).toBytes(),
                ),
            )

            // Apply through real applier and confirm pendingSync/updatedAt are preserved.
            realReadRepairApplier().apply(recordedRepairs)
            assertEquals(0, database.libraryFolderDao().getFolderById(folderId)?.pendingSync)
            assertEquals(1_000L, database.libraryFolderDao().getFolderById(folderId)?.updatedAt)
            assertEquals(0, database.libraryItemDao().getItemById(mediaId)?.pendingSync)
            assertEquals(1_000L, database.libraryItemDao().getItemById(mediaId)?.updatedAt)
            assertEquals(0, database.libraryItemDao().getItemById(docId)?.pendingSync)
            assertEquals(1_000L, database.libraryItemDao().getItemById(docId)?.updatedAt)
        }

    @Test
    fun itemMoveDeleteObserveAndUpsertPreserveStagingRemoteUrl() =
        runTest {
            val folder = folderRepository.createFolder("Projects", LibrarySegment.DOCUMENTS)
            val docId = "doc-stage"
            val stagingCipher =
                encryption.encryptString(
                    "https://staging.example/doc-stage",
                    AadContext("LibraryItemEntity", "stagingRemoteUrl", docId).toBytes(),
                )
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = docId,
                    title = encryption.encryptString("Initial", AadContext("LibraryItemEntity", "title", docId).toBytes()),
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    stagingRemoteUrl = stagingCipher,
                    createdAt = 1_000L,
                    modifiedAt = 1_000L,
                    updatedAt = 1_000L,
                ),
            )

            itemRepository.upsertItem(
                sampleItem(docId, LibrarySegment.DOCUMENTS, LibrarySourceKind.DOCGEN, folderId = null),
            )
            assertEquals(stagingCipher, database.libraryItemDao().getItemById(docId)?.stagingRemoteUrl)

            itemRepository.moveItemsToFolder(listOf(docId), folder.id)
            itemRepository.observeItemsInFolder(LibrarySegment.DOCUMENTS, folder.id).test {
                assertEquals(listOf(docId), awaitItem().map { it.id })
                cancelAndIgnoreRemainingEvents()
            }

            itemRepository.upsertItem(sampleItem("m-all", LibrarySegment.MEDIA, LibrarySourceKind.STUDIO_MEDIA))
            itemRepository.observeAllItems().test {
                assertEquals(setOf(docId, "m-all"), awaitItem().map { it.id }.toSet())
                cancelAndIgnoreRemainingEvents()
            }

            itemRepository.deleteItems(listOf(docId))
            assertNull(itemRepository.getItemById(docId))
        }

    private fun realReadRepairApplier(): SensitiveRoomReadRepairApplier =
        SensitiveRoomReadRepairApplier(
            chatDao = database.chatDao(),
            messageDao = database.messageDao(),
            messageFileDao = database.messageFileDao(),
            chatSummaryDao = database.chatSummaryDao(),
            memoriesDao = database.memoriesDao(),
            messageVisionAnalysisDao = database.messageVisionAnalysisDao(),
            webSearchSourceDao = database.webSearchSourceDao(),
            messageTranscriptSegmentDao = database.messageTranscriptSegmentDao(),
            libraryItemDao = database.libraryItemDao(),
            apiCredentialsDao = database.apiCredentialsDao(),
            apiModelConfigurationsDao = database.apiModelConfigurationsDao(),
            localModelConfigurationsDao = database.localModelConfigurationsDao(),
            ttsProviderDao = database.ttsProviderDao(),
            mediaProviderDao = database.mediaProviderDao(),
            libraryFolderDao = database.libraryFolderDao(),
            database = database,
        )

    @Test
    fun readWhenVaultLocked_failsClosed() =
        runTest {
            val docId = "locked-doc"
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = docId,
                    title = "Plaintext Title",
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    createdAt = 1_000L,
                    modifiedAt = 1_000L,
                    updatedAt = 1_000L,
                ),
            )
            encryption.unlocked = false

            assertFailsWith<SensitivePersistenceLockedException> {
                itemRepository.getItemById(docId)
            }
        }

    private fun sampleItem(
        id: String,
        segment: LibrarySegment,
        sourceKind: LibrarySourceKind,
        folderId: String? = null,
        sessionId: String? = null,
        contentHash: String? = null,
    ): LibraryItem =
        LibraryItem(
            id = id,
            title = "Title $id",
            mimeType = if (segment == LibrarySegment.MEDIA) "image/png" else "application/pdf",
            sizeBytes = 128L,
            contentHash = contentHash,
            segment = segment,
            folderId = folderId,
            createdAt = nowMillis,
            modifiedAt = nowMillis,
            provenance =
                LibraryProvenance(
                    sourceKind = sourceKind,
                    chatId = ChatId("chat-1"),
                    messageId = MessageId("msg-1"),
                    sessionId = sessionId,
                ),
            syncState = LibrarySyncState.LOCAL_ONLY,
            localUri = "file:///$id",
        )

    private class AadEnforcingLocalEncryption : LocalDataEncryptionService {
        var unlocked: Boolean = true

        override fun isUnlocked(): Boolean = unlocked

        override fun isEncrypted(stored: String): Boolean = stored.startsWith(PREFIX)

        override fun encryptString(plaintext: String): String = encryptString(plaintext, ByteArray(0))

        override fun decryptString(stored: String): String = decryptString(stored, ByteArray(0))

        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String {
            check(unlocked) { "Vault locked" }
            val aadTag = aad.decodeToString()
            return "$PREFIX$aadTag::$plaintext"
        }

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String {
            check(unlocked) { "Vault locked" }
            require(stored.startsWith(PREFIX)) { "Not encrypted" }
            val body = stored.removePrefix(PREFIX)
            val separator = body.indexOf("::")
            require(separator >= 0) { "Malformed envelope" }
            val storedAad = body.substring(0, separator)
            val expectedAad = aad.decodeToString()
            require(storedAad == expectedAad) { "AAD mismatch: expected=$expectedAad actual=$storedAad" }
            return body.substring(separator + 2)
        }

        private companion object {
            const val PREFIX = "ENC_AAD:"
        }
    }
}
