package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseExtension
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseTest
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.messageDao
import com.browntowndev.enclave.core.infrastructure.data.local.ServerContentHashEntity
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.MalformedEnvelopeException
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.security.MessageDigest
import java.util.Date

@ExtendWith(InMemoryEnclaveDatabaseExtension::class)
class RoomServerContentHashCacheTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var database: EnclaveDatabase
    private lateinit var encryption: AadKeyedFakeEncryption
    private lateinit var healer: SensitivePersistenceSelfHealer
    private lateinit var cache: RoomServerContentHashCache
    private lateinit var telemetry: FakeTelemetry

    @BeforeEach
    fun setup() {
        database = currentInMemoryEnclaveDatabase()
        encryption = AadKeyedFakeEncryption()
        healer = SensitivePersistenceSelfHealer(encryption)
        telemetry = FakeTelemetry()
        cache = RoomServerContentHashCache(database, healer, testEmitter(telemetry))
    }

    private fun testEmitter(fakeTelemetry: FakeTelemetry): SyncExpectedFailureEmitter =
        SyncExpectedFailureEmitter(
            fakeTelemetry,
            SystemClock(),
            CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )

    private fun sha3Hex(plaintext: String): String {
        val digest = MessageDigest.getInstance("SHA3-256").digest(plaintext.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private suspend fun seedSidecar(
        collectionPath: String,
        entityId: String,
        field: String,
        plaintext: String,
    ) {
        database.serverContentHashDao().upsert(
            ServerContentHashEntity(collectionPath, entityId, field, sha3Hex(plaintext)),
        )
    }

    private fun encryptWith(
        owner: String,
        field: String,
        entityId: String,
        plaintext: String,
    ): String = encryption.encryptString(plaintext, AadContext(owner, field, entityId).toBytes())

    private suspend fun seedChat(
        id: String = "chat-1",
        storedName: String,
    ) {
        database.chatDao().upsert(
            ChatEntity(
                id = ChatId(id),
                name = storedName,
                created = Date(0),
                lastModified = Date(0),
                pinned = false,
            ),
        )
    }

    @Test
    @DisplayName("SCN-HASH-CACHE-001")
    fun scnHashCache001_matchingHashAndDecryptableValueReturnsPlaintext() =
        runTest {
            seedChat(storedName = encryptWith("ChatEntity", "name", "chat-1", "My Chat"))
            seedSidecar("chats", "chat-1", "name", "My Chat")

            val plaintext = cache.localPlaintext("chats", "chat-1", "name", "name", sha3Hex("My Chat"))

            assertEquals("My Chat", plaintext)
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-002")
    fun scnHashCache002_hashMismatchReturnsNull() =
        runTest {
            seedChat(storedName = encryptWith("ChatEntity", "name", "chat-1", "My Chat"))
            seedSidecar("chats", "chat-1", "name", "My Chat")

            assertNull(cache.localPlaintext("chats", "chat-1", "name", "name", sha3Hex("Other Chat")))
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-003")
    fun scnHashCache003_noSidecarRowReturnsNull() =
        runTest {
            seedChat(storedName = encryptWith("ChatEntity", "name", "chat-1", "My Chat"))

            assertNull(cache.localPlaintext("chats", "chat-1", "name", "name", sha3Hex("My Chat")))
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-004")
    fun scnHashCache004_noRoomRowReturnsNull() =
        runTest {
            seedSidecar("chats", "chat-1", "name", "My Chat")

            assertNull(cache.localPlaintext("chats", "chat-1", "name", "name", sha3Hex("My Chat")))
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-005")
    fun scnHashCache005_undecryptableRoomValueReturnsNull() =
        runTest {
            // Stored under a different entity's AAD: local decrypt must fail.
            seedChat(storedName = encryptWith("ChatEntity", "name", "chat-other", "My Chat"))
            seedSidecar("chats", "chat-1", "name", "My Chat")

            assertNull(cache.localPlaintext("chats", "chat-1", "name", "name", sha3Hex("My Chat")))
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-006")
    fun scnHashCache006_libraryRoomRefValueDecryptsViaLegacyFallback() =
        runTest {
            // Hydration wrote the value under the legacy DocumentEntity ref,
            // then a Room read-repair re-encrypted it under the Room ownerref.
            val stored =
                encryptWith(
                    LibraryLegacyItemOwner,
                    "documentJson",
                    "doc-1",
                    "{\"blocks\":[]}",
                )
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = "doc-1",
                    title = "Report",
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    documentJson = stored,
                ),
            )
            seedSidecar("documents", "doc-1", "json", "{\"blocks\":[]}")

            val plaintext =
                cache.localPlaintext("documents", "doc-1", "json", "json", sha3Hex("{\"blocks\":[]}"))

            assertEquals("{\"blocks\":[]}", plaintext)
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-007")
    fun scnHashCache007_recordHashesWritesPresentAndDeletesCleared() =
        runTest {
            database.serverContentHashDao().upsert(
                com.browntowndev.enclave.core.infrastructure.data.local.ServerContentHashEntity(
                    "documents",
                    "doc-1",
                    "title",
                    "hash-title-old",
                ),
            )

            cache.recordHashes(
                collectionPath = "documents",
                entityId = "doc-1",
                hashes = mapOf("json" to "hash-json"),
                clearedServerFields = listOf("title"),
            )

            val dao = database.serverContentHashDao()
            assertEquals("hash-json", dao.getHash("documents", "doc-1", "json"))
            assertNull(dao.getHash("documents", "doc-1", "title"))
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-008")
    fun scnHashCache008_deleteEntityHashesRemovesAllRowsForEntity() =
        runTest {
            cache.recordHashes("documents", "doc-1", mapOf("json" to "hash-json"), emptyList())

            cache.deleteEntityHashes("documents", "doc-1")

            assertNull(database.serverContentHashDao().getHash("documents", "doc-1", "json"))
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-009")
    fun scnHashCache009_locallyEditedRoomValueFailsPlaintextHashBinding() =
        runTest {
            seedChat(storedName = encryptWith("ChatEntity", "name", "chat-1", "My Chat"))
            seedSidecar("chats", "chat-1", "name", "My Chat")
            assertEquals(
                "My Chat",
                cache.localPlaintext("chats", "chat-1", "name", "name", sha3Hex("My Chat")),
            )

            val existingChat = database.chatDao().getChatById(ChatId("chat-1"))!!
            database.chatDao().update(
                existingChat.copy(
                    name = encryptWith("ChatEntity", "name", "chat-1", "Local Edit"),
                ),
            )

            assertNull(cache.localPlaintext("chats", "chat-1", "name", "name", sha3Hex("My Chat")))
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-010")
    fun scnHashCache010_readerKeysEqualCatalogFirestoreCollections() {
        assertEquals(
            StaticSensitiveFieldCatalog().firestoreCollections(),
            roomServerContentHashValueReaders(database).keys,
        )
    }

    @Test
    @DisplayName("SCN-HASH-CACHE-011")
    fun scnHashCache011_messagesContentAndSnakeMappedFieldDecryptLocally() =
        runTest {
            seedChat(storedName = encryptWith("ChatEntity", "name", "chat-1", "Chat"))
            database.messageDao().upsert(
                MessageEntity(
                    id = MessageId("msg-1"),
                    chatId = ChatId("chat-1"),
                    content = encryptWith("MessageEntity", "content", "msg-1", "Hello"),
                    imageUrisJson =
                        encryptWith("MessageEntity", "imageUrisJson", "msg-1", "[\"file:///a.png\"]"),
                    role = Role.USER,
                ),
            )
            seedSidecar("messages", "msg-1", "content", "Hello")
            seedSidecar("messages", "msg-1", "imageUrisJson", "[\"file:///a.png\"]")

            assertEquals(
                "Hello",
                cache.localPlaintext("messages", "msg-1", "content", "content", sha3Hex("Hello")),
            )
            assertEquals(
                "[\"file:///a.png\"]",
                cache.localPlaintext(
                    "messages",
                    "msg-1",
                    "image_uris_json",
                    "imageUrisJson",
                    sha3Hex("[\"file:///a.png\"]"),
                ),
            )
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-012")
    fun scnHashCache012_documentsFullFieldSetDecryptsLocally() =
        runTest {
            val id = "doc-full"
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = id,
                    title = encryptWith(LibraryLegacyItemOwner, "title", id, "Full Report"),
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    remoteUrl = encryptWith(LibraryLegacyItemOwner, "remoteUrl", id, "https://cdn/doc.pdf"),
                    remotePreviewUrl =
                        encryptWith(LibraryLegacyItemOwner, "remotePreviewUrl", id, "https://cdn/doc.png"),
                    documentJson = encryptWith(LibraryLegacyItemOwner, "documentJson", id, "{\"doc\":true}"),
                    author = encryptWith("DocumentEntity", "author", id, "Sean"),
                    extractedText = encryptWith("DocumentEntity", "extractedText", id, "Extracted body"),
                ),
            )
            val cases =
                listOf(
                    Triple("json", "json", "{\"doc\":true}"),
                    Triple("title", "title", "Full Report"),
                    Triple("author", "author", "Sean"),
                    Triple("remote_url", "remoteUrl", "https://cdn/doc.pdf"),
                    Triple("remote_preview_url", "remotePreviewUrl", "https://cdn/doc.png"),
                    Triple("extracted_text", "extractedText", "Extracted body"),
                )
            cases.forEach { (snake, server, plaintext) ->
                seedSidecar("documents", id, server, plaintext)
                assertEquals(
                    plaintext,
                    cache.localPlaintext("documents", id, snake, server, sha3Hex(plaintext)),
                    "field=$server",
                )
            }
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-013")
    fun scnHashCache013_studioGalleryRoomBindingFieldsDecryptLocally() =
        runTest {
            val id = "gal-1"
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = id,
                    title = "Gallery title",
                    mimeType = "image/png",
                    segment = "STUDIO",
                    sourceKind = "STUDIO",
                    localUri = encryptWith(LibraryLegacyItemOwner, "localUri", id, "file:///cat.png"),
                    remoteUrl = encryptWith("StudioMediaEntity", "remoteUrl", id, "https://cdn/cat.png"),
                    remotePreviewUrl =
                        encryptWith(LibraryLegacyItemOwner, "remotePreviewUrl", id, "https://cdn/cat-thumb.png"),
                    stagingRemoteUrl =
                        encryptWith("StudioMediaEntity", "stagingRemoteUrl", id, "https://cdn/cat-staging.png"),
                    prompt = encryptWith(LibraryLegacyItemOwner, "prompt", id, "A cat"),
                ),
            )
            val cases =
                listOf(
                    Triple("prompt", "prompt", "A cat"),
                    Triple("media_uri", "mediaUri", "file:///cat.png"),
                    Triple("remote_url", "remoteUrl", "https://cdn/cat.png"),
                    Triple("remote_thumbnail_url", "remoteThumbnailUrl", "https://cdn/cat-thumb.png"),
                    Triple("staging_remote_url", "stagingRemoteUrl", "https://cdn/cat-staging.png"),
                )
            cases.forEach { (snake, server, plaintext) ->
                seedSidecar("studio_gallery", id, server, plaintext)
                assertEquals(
                    plaintext,
                    cache.localPlaintext("studio_gallery", id, snake, server, sha3Hex(plaintext)),
                    "field=$server",
                )
            }
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-014")
    fun scnHashCache014_studioAlbumsNameDecryptsLocally() =
        runTest {
            database.libraryFolderDao().upsertFolder(
                id = "album-1",
                name = encryptWith("LibraryFolderEntity", "name", "album-1", "Favorites"),
                segment = "STUDIO",
                createdAt = 0L,
                updatedAt = 0L,
                pendingSync = 0,
                deleted = false,
            )
            seedSidecar("studio_albums", "album-1", "name", "Favorites")

            assertEquals(
                "Favorites",
                cache.localPlaintext("studio_albums", "album-1", "name", "name", sha3Hex("Favorites")),
            )
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-015")
    fun scnHashCache015_libraryItemStatesStateJsonDecryptsLocally() =
        runTest {
            database.libraryItemStateDao().insertStateIfAbsent(
                LibraryItemStateEntity(
                    itemId = "doc-state-1",
                    stateJson =
                        encryptWith("LibraryItemStateEntity", "stateJson", "doc-state-1", "{\"x\":1}"),
                ),
            )
            seedSidecar("library_item_states", "doc-state-1", "stateJson", "{\"x\":1}")

            assertEquals(
                "{\"x\":1}",
                cache.localPlaintext(
                    "library_item_states",
                    "doc-state-1",
                    "state_json",
                    "stateJson",
                    sha3Hex("{\"x\":1}"),
                ),
            )
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-016")
    fun scnHashCache016_lockedVaultReturnsNullWithoutThrowOrOutcome() =
        runTest {
            seedChat(storedName = encryptWith("ChatEntity", "name", "chat-1", "My Chat"))
            seedSidecar("chats", "chat-1", "name", "My Chat")
            val lockedTelemetry = FakeTelemetry()
            val lockedCache =
                RoomServerContentHashCache(
                    database,
                    SensitivePersistenceSelfHealer(LockedFakeEncryption()),
                    testEmitter(lockedTelemetry),
                )

            assertNull(lockedCache.localPlaintext("chats", "chat-1", "name", "name", sha3Hex("My Chat")))
            assertTrue(lockedTelemetry.emittedOperationOutcomes.isEmpty())
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-017")
    fun scnHashCache017_recordFailureNeverThrowsAndEmitsOneOutcome() =
        runTest {
            val fakeDb = com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase()
            fakeDb.fakeServerContentHashDao.failOnWrite = true
            val failingTelemetry = FakeTelemetry()
            val failingCache =
                RoomServerContentHashCache(fakeDb, healer, testEmitter(failingTelemetry))

            failingCache.recordHashes("documents", "doc-1", mapOf("json" to "h"), listOf("title"))

            val outcomes = failingTelemetry.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            val outcome = outcomes.single()
            assertEquals("cloud.sync.server_content_hash_sidecar", outcome.operationName.value)
            assertEquals(false, outcome.isTerminal)
            assertEquals(
                FailureClassification.EXPECTED,
                outcome.errorType?.failureClass,
            )
        }

    @Test
    @DisplayName("SCN-HASH-CACHE-018")
    fun scnHashCache018_deleteFailureNeverThrowsAndEmitsOneOutcome() =
        runTest {
            val fakeDb = com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase()
            fakeDb.fakeServerContentHashDao.failOnWrite = true
            val failingTelemetry = FakeTelemetry()
            val failingCache =
                RoomServerContentHashCache(fakeDb, healer, testEmitter(failingTelemetry))

            failingCache.deleteEntityHashes("documents", "doc-1")

            val outcomes = failingTelemetry.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            val outcome = outcomes.single()
            assertEquals("cloud.sync.server_content_hash_sidecar", outcome.operationName.value)
            assertEquals(false, outcome.isTerminal)
        }

    // AAD-keyed fake: ciphertext embeds the AAD token, so a value encrypted
    // for another owner/field/entity fails decrypt like a real envelope.
    private class AadKeyedFakeEncryption : LocalDataEncryptionService {
        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String = PREFIX + aadText(aad) + SEPARATOR + plaintext

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String {
            val expectedPrefix = PREFIX + aadText(aad) + SEPARATOR
            if (!stored.startsWith(expectedPrefix)) {
                throw MalformedEnvelopeException(
                    com.browntowndev.enclave.core.infrastructure.data.security.MalformedEnvelopeReason.BAD_PREFIX,
                )
            }
            return stored.removePrefix(expectedPrefix)
        }

        override fun isEncrypted(stored: String): Boolean = stored.startsWith(PREFIX)

        private fun aadText(aad: ByteArray): String = aad.decodeToString()

        private companion object {
            const val PREFIX = "PCENC:v1:aes-gcm:"
            const val SEPARATOR = ":"
        }
    }

    /** Locked vault: decrypt throws [IllegalStateException], which the healer maps to locked. */
    private class LockedFakeEncryption : LocalDataEncryptionService {
        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String = "PCENC:v1:aes-gcm:$plaintext"

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String = throw IllegalStateException("vault locked")

        override fun isEncrypted(stored: String): Boolean = stored.startsWith("PCENC:v1:aes-gcm:")

        override fun isUnlocked(): Boolean = false
    }

    private companion object {
        const val LibraryLegacyItemOwner = "LibraryItemEntity"
    }
}
