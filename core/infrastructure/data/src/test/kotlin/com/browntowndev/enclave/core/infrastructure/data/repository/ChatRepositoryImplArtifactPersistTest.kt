package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.messageDao
import com.browntowndev.enclave.core.infrastructure.data.security.CryptoAtRestEncryptionService
import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.Date

@Tag("slow")
class ChatRepositoryImplArtifactPersistTest {
    private lateinit var database: FakeEnclaveDatabase
    private lateinit var libraryItemDao: LibraryItemDao
    private lateinit var repository: ChatRepositoryImpl
    private val previewPort = com.browntowndev.enclave.core.testing.FakeLibraryPreviewPort()

    @BeforeEach
    fun setup() =
        runTest {
            database = FakeEnclaveDatabase()
            libraryItemDao = database.libraryItemDao()
            repository =
                database.chatRepositoryImpl(
                    RecordingCloudSyncTrigger(),
                    ingestLibraryItem =
                        database.testIngestLibraryItemUseCase(previewPort = previewPort),
                )

            // Parent chat + message rows required by the documents table's foreign key.
            val chatId = ChatId("chat-artifact")
            database.chatDao().upsert(
                ChatEntity(id = chatId, name = "Chat", created = Date(), lastModified = Date(), pinned = false),
            )
            database.messageDao().upsert(
                MessageEntity(
                    id = MessageId("msg-artifact-1"),
                    chatId = chatId,
                    role = Role.ASSISTANT,
                    messageState = MessageState.COMPLETE,
                    content = "assistant",
                    createdAt = 1000L,
                ),
            )
        }

    @Test
    fun `persist generates ingest preview for artifact`() =
        runTest {
            repository.persistAllMessageData(
                messageId = MessageId("msg-artifact-1"),
                modelType = ModelType.DEFAULT,
                thinkingStartTime = 0L,
                thinkingEndTime = 0L,
                thinkingDuration = null,
                thinkingRaw = null,
                content = "assistant",
                messageState = MessageState.COMPLETE,
                pipelineStep = null,
                webSearchSources = emptyList(),
                artifacts = listOf(ArtifactGenerationRequest(artifactId = "doc-preview", title = "Report", content = "{}")),
                generatedMediaUris = emptyList(),
                generatedMediaAssetIds = emptyList(),
                generatedMediaTypes = emptyList(),
                generatedMediaPrompts = emptyList(),
                transcriptSegments = emptyList(),
            )

            assertEquals(listOf("doc-preview"), previewPort.requests.map { request -> request.item.id })

            val stored = libraryItemDao.getItemById("doc-preview")
            assertNotNull(stored)
            assertEquals("DOCUMENTS", stored?.segment)
            assertEquals("DOCGEN", stored?.sourceKind)
            assertEquals(MessageId("msg-artifact-1"), stored?.messageId)
        }

    @Test
    fun `FAAL-AR-01 blank accumulator does not wipe DAO json`() =
        runTest {
            libraryItemDao.insertItem(existingDocument("doc-1", "Saved"))

            repository.persistAllMessageData(
                messageId = MessageId("msg-artifact-1"),
                modelType = ModelType.DEFAULT,
                thinkingStartTime = 0L,
                thinkingEndTime = 0L,
                thinkingDuration = null,
                thinkingRaw = null,
                content = "assistant",
                messageState = MessageState.COMPLETE,
                pipelineStep = null,
                webSearchSources = emptyList(),
                artifacts = listOf(ArtifactGenerationRequest(artifactId = "doc-1", title = "Report", content = "")),
                generatedMediaUris = emptyList(),
                generatedMediaAssetIds = emptyList(),
                generatedMediaTypes = emptyList(),
                generatedMediaPrompts = emptyList(),
                transcriptSegments = emptyList(),
            )

            val stored = libraryItemDao.getItemById("doc-1")
            assertTrue(stored?.id == "doc-1", "FAAL-AR-01 inserted id")
            assertTrue(stored?.documentJson?.contains("Saved") == true, "FAAL-AR-01 preserved json")
        }

    @Test
    fun `FAAL-AR-04 failed append_blocks persist retains prior document`() =
        runTest {
            libraryItemDao.insertItem(existingDocument("doc-fail-1", "block-A"))

            repository.persistAllMessageData(
                messageId = MessageId("msg-artifact-fail"),
                modelType = ModelType.DEFAULT,
                thinkingStartTime = 0L,
                thinkingEndTime = 0L,
                thinkingDuration = null,
                thinkingRaw = null,
                content = "append_blocks error",
                messageState = MessageState.COMPLETE,
                pipelineStep = null,
                webSearchSources = emptyList(),
                artifacts = listOf(ArtifactGenerationRequest(artifactId = "doc-fail-1", title = "Report", content = "")),
                generatedMediaUris = emptyList(),
                generatedMediaAssetIds = emptyList(),
                generatedMediaTypes = emptyList(),
                generatedMediaPrompts = emptyList(),
                transcriptSegments = emptyList(),
            )

            val stored = libraryItemDao.getItemById("doc-fail-1")
            assertTrue(stored?.id == "doc-fail-1", "FAAL-AR-04 inserted id")
            assertTrue(stored?.documentJson?.contains("block-A") == true, "FAAL-AR-04 retained json")
        }

    @Test
    fun `FAAL-MD-03 empty insert forbidden over non empty document`() =
        runTest {
            val existingJson = """{"version":"1.0","blocks":[{"type":"paragraph","text":"${"x".repeat(60)}"}]}"""
            val seeded = existingDocument("doc-md-3", existingJson)
            libraryItemDao.insertItem(seeded)

            repository.persistAllMessageData(
                messageId = MessageId("msg-artifact-md"),
                modelType = ModelType.DEFAULT,
                thinkingStartTime = 0L,
                thinkingEndTime = 0L,
                thinkingDuration = null,
                thinkingRaw = null,
                content = "assistant",
                messageState = MessageState.COMPLETE,
                pipelineStep = null,
                webSearchSources = emptyList(),
                artifacts = listOf(ArtifactGenerationRequest(artifactId = "doc-md-3", title = "Report", content = "")),
                generatedMediaUris = emptyList(),
                generatedMediaAssetIds = emptyList(),
                generatedMediaTypes = emptyList(),
                generatedMediaPrompts = emptyList(),
                transcriptSegments = emptyList(),
            )

            // The stored document is byte-for-byte unchanged: no insert overwrote it.
            assertEquals(seeded, libraryItemDao.getItemById("doc-md-3"))
        }

    @Test
    fun `persist in chat with attached document replaces it in place`() =
        runTest {
            libraryItemDao.insertItem(
                existingDocument("doc-attached", "v1").copy(
                    chatId = ChatId("chat-artifact"),
                    folderId = "folder-1",
                    pinnedInLibrary = true,
                    lastOpenedAt = 5L,
                ),
            )

            repository.persistAllMessageData(
                messageId = MessageId("msg-artifact-1"),
                modelType = ModelType.DEFAULT,
                thinkingStartTime = 0L,
                thinkingEndTime = 0L,
                thinkingDuration = null,
                thinkingRaw = null,
                content = "assistant",
                messageState = MessageState.COMPLETE,
                pipelineStep = null,
                webSearchSources = emptyList(),
                artifacts = listOf(ArtifactGenerationRequest(artifactId = "doc-v2", title = "Report v2", content = "{\"v\":2}")),
                generatedMediaUris = emptyList(),
                generatedMediaAssetIds = emptyList(),
                generatedMediaTypes = emptyList(),
                generatedMediaPrompts = emptyList(),
                transcriptSegments = emptyList(),
            )

            val stored = libraryItemDao.getItemById("doc-attached")
            assertNotNull(stored)
            assertEquals("folder-1", stored?.folderId)
            assertEquals(true, stored?.pinnedInLibrary)
            assertEquals(MessageId("msg-artifact-1"), stored?.messageId)
            assertNull(libraryItemDao.getItemById("doc-v2"))
        }

    @Test
    fun `persist two artifacts replaces attached item only once`() =
        runTest {
            libraryItemDao.insertItem(
                existingDocument("doc-attached", "v1").copy(
                    chatId = ChatId("chat-artifact"),
                    folderId = "folder-1",
                    lastOpenedAt = 5L,
                ),
            )

            repository.persistAllMessageData(
                messageId = MessageId("msg-artifact-1"),
                modelType = ModelType.DEFAULT,
                thinkingStartTime = 0L,
                thinkingEndTime = 0L,
                thinkingDuration = null,
                thinkingRaw = null,
                content = "assistant",
                messageState = MessageState.COMPLETE,
                pipelineStep = null,
                webSearchSources = emptyList(),
                artifacts =
                    listOf(
                        ArtifactGenerationRequest(artifactId = "doc-v2", title = "Report v2", content = "{\"v\":2}"),
                        ArtifactGenerationRequest(artifactId = "doc-v3", title = "Report v3", content = "{\"v\":3}"),
                    ),
                generatedMediaUris = emptyList(),
                generatedMediaAssetIds = emptyList(),
                generatedMediaTypes = emptyList(),
                generatedMediaPrompts = emptyList(),
                transcriptSegments = emptyList(),
            )

            val replaced = libraryItemDao.getItemById("doc-attached")
            assertNotNull(replaced)
            assertTrue(replaced?.documentJson.orEmpty().contains("\"v\":2"), "first artifact replaces attached item")
            assertEquals("folder-1", replaced?.folderId)
            assertNull(libraryItemDao.getItemById("doc-v2"))
            assertNotNull(libraryItemDao.getItemById("doc-v3"))
        }

    @Test
    fun `chat documents query excludes soft deleted cac item`() =
        runTest {
            libraryItemDao.insertItem(
                cacDocument("cac-live").copy(chatId = ChatId("chat-artifact")),
            )
            libraryItemDao.insertItem(
                cacDocument("cac-deleted").copy(chatId = ChatId("chat-artifact"), deleted = true),
            )

            val ids = libraryItemDao.observeDocgenItemsByChatId(ChatId("chat-artifact")).first().map { it.id }

            assertTrue(ids.contains("cac-live"))
            assertTrue(!ids.contains("cac-deleted"))
        }

    private fun cacDocument(id: String): LibraryItemEntity =
        LibraryItemEntity(
            id = id,
            title = "CAC Doc",
            mimeType = "text/html",
            segment = "DOCUMENTS",
            sourceKind = "CAC",
            pendingSync = 0,
        )

    private fun existingDocument(
        id: String,
        json: String,
    ): LibraryItemEntity =
        LibraryItemEntity(
            id = id,
            title = encrypted("Report"),
            mimeType = "application/json",
            segment = "DOCUMENTS",
            sourceKind = "DOCGEN",
            messageId = MessageId("msg-artifact-1"),
            documentJson = encrypted(json),
            author = null,
            targetFormat = null,
            pendingSync = 0,
        )

    private fun encrypted(value: String): String = "${CryptoAtRestEncryptionService.ENVELOPE_PREFIX}$value"
}
