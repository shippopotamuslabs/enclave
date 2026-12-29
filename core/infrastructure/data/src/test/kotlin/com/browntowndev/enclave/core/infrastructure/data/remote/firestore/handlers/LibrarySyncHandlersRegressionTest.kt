@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for FirebaseFirestore DocumentSnapshot/DocumentReference/CollectionReference, which have no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.FakeLibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLibraryItemStore
import com.browntowndev.enclave.core.infrastructure.data.FakeMessageDaos
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageWithFiles
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.reencryptForFirestore
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testEmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertFailsWith

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class LibrarySyncHandlersRegressionTest {
    @Test
    fun `document upsertLocal preserves local metadata and skips rewrite or reembed on fresh IV equal timestamp`() =
        runTest {
            val encryption = RandomIvAadEncryption()
            val messageDaos = FakeMessageDaos()
            val messageId = MessageId("msg-doc")
            messageDaos.dao.upsert(
                MessageEntity(
                    id = messageId,
                    chatId = ChatId("chat-1"),
                    content = "hi",
                    role = Role.ASSISTANT,
                    messageState = MessageState.COMPLETE,
                    updatedAt = 1L,
                ),
            )
            val store = FakeLibraryItemStore()
            val itemDao = RecordingInsertLibraryItemDao(store)
            val coordinator = testEmbeddingRegenerationCoordinator()
            val ctx =
                testSyncContext(
                    daos = testFirestoreSyncDaos(messageDao = messageDaos.dao, libraryItemDao = itemDao),
                    localEncryption = encryption,
                    embeddingCoordinator = coordinator,
                )
            val handler = DocumentSyncHandler(ctx)

            val docId = "doc-1"
            val existing =
                LibraryItemEntity(
                    id = docId,
                    title = encryption.encryptString("Plan", AadContext("LibraryItemEntity", "title", docId).toBytes()),
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    folderId = "folder-local",
                    pinnedInLibrary = true,
                    pinnedToHistory = true,
                    lastOpenedAt = 999L,
                    sizeBytes = 2048L,
                    contentHash = "sha256-local",
                    previewUri = encryption.encryptString("file:///preview.png", AadContext("LibraryItemEntity", "previewUri", docId).toBytes()),
                    localUri = encryption.encryptString("file:///local.pdf", AadContext("LibraryItemEntity", "localUri", docId).toBytes()),
                    remoteUrl = encryption.encryptString("https://r/doc", AadContext("LibraryItemEntity", "remoteUrl", docId).toBytes()),
                    remotePreviewUrl =
                        encryption.encryptString("https://r/prev", AadContext("LibraryItemEntity", "remotePreviewUrl", docId).toBytes()),
                    stagingRemoteUrl =
                        encryption.encryptString("https://r/stage", AadContext("LibraryItemEntity", "stagingRemoteUrl", docId).toBytes()),
                    isInteractiveHtml = true,
                    extractedText = encryption.encryptString("extracted", AadContext("LibraryItemEntity", "extractedText", docId).toBytes()),
                    stateSchemaJson = """{"version":1}""",
                    schemaVersion = 1,
                    schemaHash = "schema-hash",
                    sourceKind = "DOCGEN",
                    chatId = ChatId("chat-1"),
                    messageId = messageId,
                    documentJson = encryption.encryptString("""{"blocks":[]}""", AadContext("LibraryItemEntity", "documentJson", docId).toBytes()),
                    author = encryption.encryptString("Alice", AadContext("LibraryItemEntity", "author", docId).toBytes()),
                    createdAt = 100L,
                    modifiedAt = 400L,
                    updatedAt = 500L,
                    pendingSync = 0,
                )
            store.put(existing)

            // Same plaintext encrypted with a fresh random IV, same timestamp -> no rewrite, no re-embed.
            val sameTimestampIncoming =
                LibraryItemEntity(
                    id = docId,
                    title = encryption.encryptString("Plan", AadContext("LibraryItemEntity", "title", docId).toBytes()),
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    chatId = ChatId("chat-1"),
                    messageId = messageId,
                    localUri = encryption.encryptString("", AadContext("LibraryItemEntity", "localUri", docId).toBytes()),
                    documentJson = encryption.encryptString("""{"blocks":[]}""", AadContext("LibraryItemEntity", "documentJson", docId).toBytes()),
                    author = encryption.encryptString("Alice", AadContext("LibraryItemEntity", "author", docId).toBytes()),
                    createdAt = 100L,
                    modifiedAt = 400L,
                    updatedAt = 500L,
                    pendingSync = 0,
                )

            val outcomeEqual = handler.upsertLocal(sameTimestampIncoming, mockk(relaxed = true), overwrite = false)
            assertEquals(UpsertLocalOutcome.Applied, outcomeEqual)
            assertEquals(0, itemDao.insertCount)
            assertFalse(coordinator.hasPendingWork())

            // Newer remote timestamp preserves all local-only fields.
            val newerIncoming = sameTimestampIncoming.copy(updatedAt = 600L)
            val outcomeNewer = handler.upsertLocal(newerIncoming, mockk(relaxed = true), overwrite = false)
            assertEquals(UpsertLocalOutcome.Applied, outcomeNewer)
            assertEquals(1, itemDao.insertCount)
            val merged = requireNotNull(itemDao.getItemById(docId)) { "Expected merged document $docId" }
            assertEquals("folder-local", merged.folderId)
            assertTrue(merged.pinnedInLibrary)
            assertTrue(merged.pinnedToHistory)
            assertEquals(999L, merged.lastOpenedAt)
            assertEquals(2048L, merged.sizeBytes)
            assertEquals("sha256-local", merged.contentHash)
            assertEquals(existing.localUri, merged.localUri)
            assertEquals(existing.previewUri, merged.previewUri)
            assertEquals(existing.remoteUrl, merged.remoteUrl)
            assertEquals(existing.remotePreviewUrl, merged.remotePreviewUrl)
            assertEquals(existing.stagingRemoteUrl, merged.stagingRemoteUrl)
            assertTrue(merged.isInteractiveHtml)
            assertEquals(existing.extractedText, merged.extractedText)
            assertEquals("""{"version":1}""", merged.stateSchemaJson)
            assertEquals(1, merged.schemaVersion)
            assertEquals("schema-hash", merged.schemaHash)
            assertFalse(coordinator.hasPendingWork())
        }

    @Test
    fun `studio media upsertLocal preserves local file uri and metadata on fresh IV equal timestamp`() =
        runTest {
            val encryption = RandomIvAadEncryption()
            val store = FakeLibraryItemStore()
            val itemDao = RecordingInsertLibraryItemDao(store)
            val folderDao = FakeLibraryFolderDao()
            folderDao.upsertFolder("album-1", "Trips", "MEDIA", 1L, 1L, 0, false)
            val ctx =
                testSyncContext(
                    daos = testFirestoreSyncDaos(libraryItemDao = itemDao, libraryFolderDao = folderDao),
                    localEncryption = encryption,
                )
            val handler = StudioMediaSyncHandler(ctx)

            val mediaId = "media-1"
            val existing =
                LibraryItemEntity(
                    id = mediaId,
                    title = encryption.encryptString("Sunset", AadContext("LibraryItemEntity", "title", mediaId).toBytes()),
                    mimeType = "image/png",
                    segment = "MEDIA",
                    folderId = "album-1",
                    sourceKind = "STUDIO_MEDIA",
                    syncStatus = "UPLOADED",
                    localUri = encryption.encryptString("file:///local.png", AadContext("LibraryItemEntity", "localUri", mediaId).toBytes()),
                    remoteUrl = encryption.encryptString("https://r/1", AadContext("LibraryItemEntity", "remoteUrl", mediaId).toBytes()),
                    stagingRemoteUrl =
                        encryption.encryptString("https://r/stage", AadContext("LibraryItemEntity", "stagingRemoteUrl", mediaId).toBytes()),
                    previewUri = encryption.encryptString("file:///thumb.png", AadContext("LibraryItemEntity", "previewUri", mediaId).toBytes()),
                    sizeBytes = 512L,
                    contentHash = "sha256-m",
                    pinnedInLibrary = true,
                    pinnedToHistory = true,
                    lastOpenedAt = 777L,
                    prompt = encryption.encryptString("Sunset", AadContext("LibraryItemEntity", "prompt", mediaId).toBytes()),
                    mediaType = "IMAGE",
                    createdAt = 100L,
                    modifiedAt = 500L,
                    updatedAt = 500L,
                    pendingSync = 0,
                )
            store.put(existing)

            val incoming =
                LibraryItemEntity(
                    id = mediaId,
                    title = encryption.encryptString("Sunset", AadContext("LibraryItemEntity", "title", mediaId).toBytes()),
                    mimeType = "image/png",
                    segment = "MEDIA",
                    folderId = "album-1",
                    sourceKind = "STUDIO_MEDIA",
                    syncStatus = "UPLOADED",
                    localUri = encryption.encryptString("", AadContext("LibraryItemEntity", "localUri", mediaId).toBytes()),
                    remoteUrl = encryption.encryptString("https://r/1", AadContext("LibraryItemEntity", "remoteUrl", mediaId).toBytes()),
                    prompt = encryption.encryptString("Sunset", AadContext("LibraryItemEntity", "prompt", mediaId).toBytes()),
                    mediaType = "IMAGE",
                    createdAt = 100L,
                    modifiedAt = 500L,
                    updatedAt = 500L,
                    pendingSync = 0,
                )

            assertEquals(UpsertLocalOutcome.Applied, handler.upsertLocal(incoming, mockk(relaxed = true), overwrite = false))
            assertEquals(0, itemDao.insertCount)

            val newer = incoming.copy(updatedAt = 600L)
            assertEquals(UpsertLocalOutcome.Applied, handler.upsertLocal(newer, mockk(relaxed = true), overwrite = false))
            assertEquals(1, itemDao.insertCount)
            val merged = requireNotNull(itemDao.getItemById(mediaId)) { "Expected merged media $mediaId" }
            assertEquals(existing.localUri, merged.localUri)
            assertEquals(existing.stagingRemoteUrl, merged.stagingRemoteUrl)
            assertEquals(existing.previewUri, merged.previewUri)
            assertEquals(512L, merged.sizeBytes)
            assertEquals("sha256-m", merged.contentHash)
            assertTrue(merged.pinnedInLibrary)
            assertTrue(merged.pinnedToHistory)
            assertEquals(777L, merged.lastOpenedAt)
        }

    @Test
    fun `studio album and media fromFirestore return null when decryption fails`() {
        val encryption = RandomIvAadEncryption()
        val ctx = testSyncContext(localEncryption = encryption)
        val albumHandler = StudioAlbumSyncHandler(ctx)
        val mediaHandler = StudioMediaSyncHandler(ctx)

        val badAlbumDoc = snapshotWith(collection = "studio_albums", id = "a-bad", strings = mapOf("name" to "RIV:corrupt"))
        assertNull(albumHandler.fromFirestore(badAlbumDoc))

        val badMediaDoc =
            snapshotWith(
                collection = "studio_gallery",
                id = "m-bad",
                strings = mapOf("prompt" to "RIV:corrupt", "media_type" to "IMAGE"),
            )
        assertNull(mediaHandler.fromFirestore(badMediaDoc))
    }

    @Test
    fun `reencryptForFirestore fails closed when decryption fails`() {
        val encryption = RandomIvAadEncryption()
        val ctx = testSyncContext(localEncryption = encryption)

        assertFailsWith<IllegalStateException> {
            "RIV:corrupt".reencryptForFirestore(
                ctx = ctx,
                binding = RoomFieldBinding("LibraryItemEntity", "documentJson", "doc-bad"),
                collectionPath = "documents",
                firestoreSnakeField = "json",
            )
        }
    }

    @Test
    fun `studio album handler round trips DOCUMENTS folder segment`() =
        runTest {
            val encryption = RandomIvAadEncryption()
            val folderDao = FakeLibraryFolderDao()
            val ctx = testSyncContext(daos = testFirestoreSyncDaos(libraryFolderDao = folderDao), localEncryption = encryption)
            val handler = StudioAlbumSyncHandler(ctx)
            val encryptedName = encryption.encryptString("Reports", AadContext("LibraryFolderEntity", "name", "f-doc").toBytes())
            val localFolder =
                com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity(
                    id = "f-doc",
                    name = encryptedName,
                    segment = "DOCUMENTS",
                    createdAt = 10L,
                    updatedAt = 20L,
                    pendingSync = 1,
                )
            val payload = handler.toFirestore(localFolder)
            assertEquals("DOCUMENTS", payload["segment"])

            val snap =
                snapshotWith(
                    collection = "studio_albums",
                    id = "f-doc",
                    strings = mapOf("name" to payload["name"] as String, "segment" to "DOCUMENTS"),
                )
            val decoded = requireNotNull(handler.fromFirestore(snap)) { "Expected decoded DOCUMENTS folder" }
            assertEquals("DOCUMENTS", decoded.segment)
        }

    @Test
    fun `document upsertLocal skips when folderId parent is missing`() =
        runTest {
            val encryption = RandomIvAadEncryption()
            val store = FakeLibraryItemStore()
            val itemDao = RecordingInsertLibraryItemDao(store)
            val folderDao = FakeLibraryFolderDao()
            val ctx =
                testSyncContext(
                    daos = testFirestoreSyncDaos(libraryItemDao = itemDao, libraryFolderDao = folderDao),
                    localEncryption = encryption,
                )
            val handler = DocumentSyncHandler(ctx)
            val docId = "doc-missing-folder"
            val incoming =
                LibraryItemEntity(
                    id = docId,
                    title = encryption.encryptString("Orphan", AadContext("LibraryItemEntity", "title", docId).toBytes()),
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    folderId = "missing-folder",
                    sourceKind = "CAC",
                    localUri = encryption.encryptString("", AadContext("LibraryItemEntity", "localUri", docId).toBytes()),
                    updatedAt = 200L,
                    pendingSync = 0,
                )

            val outcome = handler.upsertLocal(incoming, mockk(relaxed = true), overwrite = false)

            assertTrue(outcome is UpsertLocalOutcome.Skipped)
            assertEquals(0, itemDao.insertCount)
        }

    @Test
    fun `document upsertLocal invalidates stale localUri and previewUri on remote content_hash or remote_url change`() =
        runTest {
            val encryption = RandomIvAadEncryption()
            val store = FakeLibraryItemStore()
            val itemDao = RecordingInsertLibraryItemDao(store)
            val ctx =
                testSyncContext(
                    daos = testFirestoreSyncDaos(libraryItemDao = itemDao),
                    localEncryption = encryption,
                )
            val handler = DocumentSyncHandler(ctx)
            val docId = "doc-stale"
            val existing =
                LibraryItemEntity(
                    id = docId,
                    title = encryption.encryptString("Report", AadContext("LibraryItemEntity", "title", docId).toBytes()),
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "CAC",
                    contentHash = "hash-v1",
                    localUri = encryption.encryptString("file:///old.pdf", AadContext("LibraryItemEntity", "localUri", docId).toBytes()),
                    previewUri = encryption.encryptString("file:///old.png", AadContext("LibraryItemEntity", "previewUri", docId).toBytes()),
                    remoteUrl = encryption.encryptString("https://r/v1", AadContext("LibraryItemEntity", "remoteUrl", docId).toBytes()),
                    remotePreviewUrl =
                        encryption.encryptString("https://r/prev-v1", AadContext("LibraryItemEntity", "remotePreviewUrl", docId).toBytes()),
                    updatedAt = 100L,
                    pendingSync = 0,
                )
            store.put(existing)

            val hashChangedDoc =
                snapshotWith(
                    collection = "documents",
                    id = docId,
                    strings = mapOf("content_hash" to "hash-v2"),
                )
            val incomingHashChange =
                existing.copy(
                    contentHash = "hash-v2",
                    updatedAt = 200L,
                    localUri = encryption.encryptString("", AadContext("LibraryItemEntity", "localUri", docId).toBytes()),
                    previewUri = null,
                )
            handler.upsertLocal(incomingHashChange, hashChangedDoc, overwrite = false)
            val afterHash = requireNotNull(itemDao.getItemById(docId)) { "Expected item after hash change" }
            assertEquals(
                "",
                encryption.decryptString(afterHash.localUri, AadContext("LibraryItemEntity", "localUri", docId).toBytes()),
            )
            assertNull(afterHash.previewUri)

            // Also verify remote_url change alone (without content_hash) clears localUri while keeping previewUri.
            val existing2 =
                existing.copy(
                    id = "doc-url",
                    title = encryption.encryptString("Report", AadContext("LibraryItemEntity", "title", "doc-url").toBytes()),
                    localUri = encryption.encryptString("file:///old2.pdf", AadContext("LibraryItemEntity", "localUri", "doc-url").toBytes()),
                    previewUri = encryption.encryptString("file:///old2.png", AadContext("LibraryItemEntity", "previewUri", "doc-url").toBytes()),
                    remoteUrl = encryption.encryptString("https://r/u1", AadContext("LibraryItemEntity", "remoteUrl", "doc-url").toBytes()),
                    remotePreviewUrl =
                        encryption.encryptString("https://r/p1", AadContext("LibraryItemEntity", "remotePreviewUrl", "doc-url").toBytes()),
                )
            store.put(existing2)
            val incomingUrlChange =
                existing2.copy(
                    remoteUrl = encryption.encryptString("https://r/u2", AadContext("LibraryItemEntity", "remoteUrl", "doc-url").toBytes()),
                    updatedAt = 200L,
                )
            handler.upsertLocal(incomingUrlChange, snapshotWith("documents", "doc-url", emptyMap()), overwrite = false)
            val afterUrl = requireNotNull(itemDao.getItemById("doc-url")) { "Expected item after url change" }
            assertEquals(
                "",
                encryption.decryptString(afterUrl.localUri, AadContext("LibraryItemEntity", "localUri", "doc-url").toBytes()),
            )
            assertEquals(existing2.previewUri, afterUrl.previewUri)
        }

    @Test
    fun `document fromFirestore returns null when remote_url decryption fails`() {
        val encryption = RandomIvAadEncryption()
        val ctx = testSyncContext(localEncryption = encryption)
        val handler = DocumentSyncHandler(ctx)
        val badDoc =
            snapshotWith(
                collection = "documents",
                id = "doc-bad-url",
                strings =
                    mapOf(
                        "title" to encryption.encryptString("Doc", AadContext("LibraryItemEntity", "title", "doc-bad-url").toBytes()),
                        "source_kind" to "CAC",
                        "remote_url" to "RIV:corrupt",
                    ),
            )

        assertNull(handler.fromFirestore(badDoc))
    }

    @Test
    fun `studio media upsertLocal adopts remote pinned_in_library and size_bytes while keeping local file uri`() =
        runTest {
            val encryption = RandomIvAadEncryption()
            val store = FakeLibraryItemStore()
            val itemDao = RecordingInsertLibraryItemDao(store)
            val folderDao = FakeLibraryFolderDao()
            folderDao.upsertFolder("album-1", "Trips", "MEDIA", 1L, 1L, 0, false)
            val ctx =
                testSyncContext(
                    daos = testFirestoreSyncDaos(libraryItemDao = itemDao, libraryFolderDao = folderDao),
                    localEncryption = encryption,
                )
            val handler = StudioMediaSyncHandler(ctx)
            val mediaId = "media-pin"
            val existing =
                LibraryItemEntity(
                    id = mediaId,
                    title = encryption.encryptString("Sunset", AadContext("LibraryItemEntity", "title", mediaId).toBytes()),
                    mimeType = "image/png",
                    segment = "MEDIA",
                    folderId = "album-1",
                    sourceKind = "STUDIO_MEDIA",
                    syncStatus = "UPLOADED",
                    localUri = encryption.encryptString("file:///local.png", AadContext("LibraryItemEntity", "localUri", mediaId).toBytes()),
                    remoteUrl = encryption.encryptString("https://r/1", AadContext("LibraryItemEntity", "remoteUrl", mediaId).toBytes()),
                    sizeBytes = 512L,
                    pinnedInLibrary = false,
                    pinnedToHistory = false,
                    prompt = encryption.encryptString("Sunset", AadContext("LibraryItemEntity", "prompt", mediaId).toBytes()),
                    mediaType = "IMAGE",
                    createdAt = 100L,
                    modifiedAt = 500L,
                    updatedAt = 500L,
                    pendingSync = 0,
                )
            store.put(existing)

            val incoming =
                existing.copy(
                    localUri = encryption.encryptString("https://r/1", AadContext("LibraryItemEntity", "localUri", mediaId).toBytes()),
                    sizeBytes = 1024L,
                    pinnedInLibrary = true,
                    pinnedToHistory = true,
                    updatedAt = 600L,
                )
            val snap =
                snapshotWith(
                    collection = "studio_gallery",
                    id = mediaId,
                    strings = mapOf("size_bytes" to "1024", "pinned_in_library" to "true", "pinned_to_history" to "true"),
                )
            every { snap.contains("size_bytes") } returns true
            every { snap.contains("pinned_in_library") } returns true
            every { snap.contains("pinned_to_history") } returns true

            handler.upsertLocal(incoming, snap, overwrite = false)
            val merged = requireNotNull(itemDao.getItemById(mediaId)) { "Expected merged media $mediaId" }
            assertEquals(1024L, merged.sizeBytes)
            assertTrue(merged.pinnedInLibrary)
            assertTrue(merged.pinnedToHistory)
            assertEquals(
                "file:///local.png",
                encryption.decryptString(merged.localUri, AadContext("LibraryItemEntity", "localUri", mediaId).toBytes()),
            )
        }

    private fun snapshotWith(
        collection: String,
        id: String,
        strings: Map<String, String>,
    ): DocumentSnapshot {
        val collectionRef = mockk<CollectionReference>(relaxed = true)
        every { collectionRef.id } returns collection
        val docRef = mockk<DocumentReference>(relaxed = true)
        every { docRef.parent } returns collectionRef
        return mockk<DocumentSnapshot>(relaxed = true) {
            every { this@mockk.id } returns id
            every { reference } returns docRef
            every { getString(any()) } answers { strings[firstArg<String>()] }
            every { contains(any<String>()) } answers { strings.containsKey(firstArg<String>()) }
            every { getLong(any()) } returns 100L
            every { getBoolean(any()) } returns false
            every { getBlob(any()) } returns null
        }
    }

    private class RecordingInsertLibraryItemDao(
        store: FakeLibraryItemStore,
    ) : FakeLibraryItemDao(store) {
        var insertCount = 0

        override suspend fun insertItem(item: LibraryItemEntity) {
            insertCount++
            super.insertItem(item)
        }
    }

    private class RandomIvAadEncryption : LocalDataEncryptionService {
        private var counter = 0

        override fun isUnlocked(): Boolean = true

        override fun isEncrypted(stored: String): Boolean = stored.startsWith(PREFIX)

        override fun encryptString(plaintext: String): String = encryptString(plaintext, ByteArray(0))

        override fun decryptString(stored: String): String = decryptString(stored, ByteArray(0))

        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String {
            counter++
            val aadB64 = java.util.Base64.getEncoder().encodeToString(aad)
            return "$PREFIX$counter:$aadB64:$plaintext"
        }

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String {
            require(stored.startsWith(PREFIX)) { "Not encrypted" }
            val parts = stored.removePrefix(PREFIX).split(":", limit = 3)
            require(parts.size == 3) { "Malformed envelope" }
            val storedAad = java.util.Base64.getDecoder().decode(parts[1])
            require(storedAad.contentEquals(aad)) { "AAD mismatch" }
            return parts[2]
        }

        private companion object {
            const val PREFIX = "RIV:"
        }
    }
}
