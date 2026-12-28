package com.browntowndev.enclave.core.infrastructure.data.artifact

import androidx.sqlite.db.SupportSQLiteQuery
import com.browntowndev.enclave.core.infrastructure.data.FakeEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.ArtifactBlockEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.repository.testSensitiveSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.CryptoAtRestEncryptionService
import com.browntowndev.enclave.core.testing.FakeDocumentValidationPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets

class ArtifactToolExecutorImplTest {
    private val enc = CryptoAtRestEncryptionService.ENVELOPE_PREFIX

    private val documentValidation = FakeDocumentValidationPort()

    @Test
    fun `execute returns success for start_artifact with title only`() =
        runTest {
            val itemDao = LocalFakeLibraryItemDao()
            val cut =
                ArtifactToolExecutor(
                    libraryItemDao = itemDao,
                    artifactBlockEmbeddingDao = LocalFakeArtifactBlockEmbeddingDao(),
                    embeddingDao = FakeEmbeddingDao(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    documentValidation = documentValidation,
                    healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
                    externalScope = TestScope(),
                )
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    assistantMessageId = MessageId("assistant-123"),
                    toolName = ToolDefinition.START_ARTIFACT.name,
                    argumentsJson = """{"title":"Report"}""",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                )
            val result = cut.execute(request)
            assertTrue(result.resultJson.contains("\"status\":\"success\""))
            assertTrue(result.resultJson.contains("\"artifactId\""))
            assertTrue(result.resultJson.contains("isComplete"))
            val capturedDocument = itemDao.insertedItems.single()
            assertEquals("${enc}Report", capturedDocument.title)
            assertTrue(capturedDocument.documentJson!!.startsWith(enc))
            assertEquals(0, capturedDocument.pendingSync)
        }

    @Test
    fun `execute rejects start_artifact with unknown keys such as targetFormat`() =
        runTest {
            val validation = FakeDocumentValidationPort()
            validation.validateStartArtifactArgsResult =
                Result.failure(IllegalArgumentException("unknown field targetFormat"))
            val cut =
                ArtifactToolExecutor(
                    libraryItemDao = LocalFakeLibraryItemDao(),
                    artifactBlockEmbeddingDao = LocalFakeArtifactBlockEmbeddingDao(),
                    embeddingDao = FakeEmbeddingDao(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    documentValidation = validation,
                    healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
                    externalScope = TestScope(),
                )
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    assistantMessageId = MessageId("assistant-123"),
                    toolName = ToolDefinition.START_ARTIFACT.name,
                    argumentsJson = """{"title":"Report","targetFormat":"WORD"}""",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                )
            val result = cut.execute(request)
            assertTrue(result.resultJson.contains("TOOL_ARGUMENTS_VIOLATION"))
        }

    @Test
    fun `appendBlocks returns schema violation and skips persist when validation fails`() =
        runTest {
            val itemDao = LocalFakeLibraryItemDao()
            val validation = FakeDocumentValidationPort()
            itemDao.itemsById["aid"] =
                LibraryItemEntity(
                    id = "aid",
                    messageId = MessageId("assistant-123"),
                    title = "${enc}T",
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    author = null,
                    targetFormat = MimeType.PDF,
                    documentJson = """$enc{"version":"1.0","metadata":{"title":"T"},"blocks":[]}""",
                )
            validation.validateResult =
                Result.failure(
                    IllegalArgumentException("heading block missing required field \"level\""),
                )

            val cut =
                ArtifactToolExecutor(
                    libraryItemDao = itemDao,
                    artifactBlockEmbeddingDao = LocalFakeArtifactBlockEmbeddingDao(),
                    embeddingDao = FakeEmbeddingDao(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    documentValidation = validation,
                    healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
                    externalScope = TestScope(),
                )

            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    assistantMessageId = MessageId("assistant-123"),
                    toolName = ToolDefinition.APPEND_BLOCKS.name,
                    argumentsJson = """{"artifactId":"aid","blocks":[{"type":"heading","text":"x"}],"isComplete":false}""",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                )
            val result = cut.execute(request)
            assertTrue(result.resultJson.contains("DOCUMENT_SCHEMA_VIOLATION"))
            assertTrue(result.resultJson.contains("validationDetails"))
            assertTrue(result.resultJson.contains("heading block missing"))
            assertTrue(itemDao.updatedItems.isEmpty())
        }

    @Test
    fun `appendBlocks embedding CancellationException cancels the loop instead of continuing`() =
        runTest {
            val itemDao = LocalFakeLibraryItemDao()
            itemDao.itemsById["aid"] =
                LibraryItemEntity(
                    id = "aid",
                    messageId = MessageId("assistant-123"),
                    title = "${enc}T",
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    author = null,
                    targetFormat = MimeType.PDF,
                    documentJson = """$enc{"version":"1.0","metadata":{"title":"T"},"blocks":[]}""",
                )
            val embeddingEngine =
                FakeEmbeddingEngine().apply {
                    failure = kotlinx.coroutines.CancellationException("embedding cancelled")
                }
            val externalScope = TestScope()
            val cut =
                ArtifactToolExecutor(
                    libraryItemDao = itemDao,
                    artifactBlockEmbeddingDao = LocalFakeArtifactBlockEmbeddingDao(),
                    embeddingDao = FakeEmbeddingDao(),
                    embeddingEngine = embeddingEngine,
                    documentValidation = documentValidation,
                    healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
                    externalScope = externalScope,
                )
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    assistantMessageId = MessageId("assistant-123"),
                    toolName = ToolDefinition.APPEND_BLOCKS.name,
                    argumentsJson =
                        """{"artifactId":"aid","blocks":[{"type":"paragraph","text":"first"},{"type":"paragraph","text":"second"}],"isComplete":false}""",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                )
            val result = cut.execute(request)
            assertTrue(result.resultJson.contains("\"status\":\"success\""))
            externalScope.testScheduler.advanceUntilIdle()
            // Cancellation propagates out of the embedding loop (ENC-774):
            // the second block is never embedded, unlike the swallow path.
            assertEquals(1, embeddingEngine.queries.size)
        }

    @Test
    fun `appendBlocks incomplete includes isComplete reminder in message`() =
        runTest {
            val itemDao = LocalFakeLibraryItemDao()
            itemDao.itemsById["aid"] =
                LibraryItemEntity(
                    id = "aid",
                    messageId = MessageId("assistant-123"),
                    title = "${enc}T",
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    author = null,
                    targetFormat = MimeType.PDF,
                    documentJson = """$enc{"version":"1.0","metadata":{"title":"T"},"blocks":[]}""",
                )
            val cut =
                ArtifactToolExecutor(
                    libraryItemDao = itemDao,
                    artifactBlockEmbeddingDao = LocalFakeArtifactBlockEmbeddingDao(),
                    embeddingDao = FakeEmbeddingDao(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    documentValidation = documentValidation,
                    healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
                    externalScope = TestScope(),
                )

            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    assistantMessageId = MessageId("assistant-123"),
                    toolName = ToolDefinition.APPEND_BLOCKS.name,
                    argumentsJson =
                        """{"artifactId":"aid","blocks":[{"type":"paragraph","text":"hi"}],"isComplete":false}""",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                )
            val result = cut.execute(request)
            assertTrue(result.resultJson.contains("isComplete"), "incomplete result must mention isComplete")
            // Regression: old message instructed a separate empty-blocks finalization call, which
            // caused model fragmentation. The new message must not encourage that pattern.
            assertTrue(
                !result.resultJson.contains("blocks empty"),
                "must not tell model to make a separate empty-blocks call",
            )
            assertTrue(
                result.resultJson.contains("same call"),
                "must instruct final blocks + isComplete in the same call",
            )
            val updatedDocument = itemDao.updatedItems.single()
            assertEquals(0, updatedDocument.pendingSync)
            assertTrue(updatedDocument.documentJson!!.startsWith(enc))
        }

    @Test
    fun `appendBlocks complete marks encrypted document pending sync`() =
        runTest {
            val itemDao = LocalFakeLibraryItemDao()
            itemDao.itemsById["aid"] =
                LibraryItemEntity(
                    id = "aid",
                    messageId = MessageId("assistant-123"),
                    title = "${enc}T",
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    author = null,
                    targetFormat = MimeType.PDF,
                    documentJson = """$enc{"version":"1.0","metadata":{"title":"T"},"blocks":[]}""",
                )
            val cut =
                ArtifactToolExecutor(
                    libraryItemDao = itemDao,
                    artifactBlockEmbeddingDao = LocalFakeArtifactBlockEmbeddingDao(),
                    embeddingDao = FakeEmbeddingDao(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    documentValidation = documentValidation,
                    healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
                    externalScope = TestScope(),
                )

            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    assistantMessageId = MessageId("assistant-123"),
                    toolName = ToolDefinition.APPEND_BLOCKS.name,
                    argumentsJson =
                        """{"artifactId":"aid","blocks":[{"type":"paragraph","text":"hi"}],"isComplete":true}""",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                )
            val result = cut.execute(request)
            assertTrue(result.resultJson.contains("\"isComplete\":true"))
            val updatedDocument = itemDao.updatedItems.single()
            assertEquals(1, updatedDocument.pendingSync)
            assertTrue(updatedDocument.documentJson!!.startsWith(enc))
        }

    @Test
    fun `FAAL-RC-04 canonicalized append_blocks args pass docgen validation`() =
        runTest {
            val itemDao = LocalFakeLibraryItemDao()
            itemDao.itemsById["art-exec-1"] =
                LibraryItemEntity(
                    id = "art-exec-1",
                    messageId = MessageId("assistant-123"),
                    title = "${enc}T",
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    author = null,
                    targetFormat = MimeType.PDF,
                    documentJson = """$enc{"version":"1.0","metadata":{"title":"T"},"blocks":[]}""",
                )
            val cut =
                ArtifactToolExecutor(
                    libraryItemDao = itemDao,
                    artifactBlockEmbeddingDao = LocalFakeArtifactBlockEmbeddingDao(),
                    embeddingDao = FakeEmbeddingDao(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    documentValidation = documentValidation,
                    healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
                    externalScope = TestScope(),
                )
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    assistantMessageId = MessageId("assistant-123"),
                    toolName = ToolDefinition.APPEND_BLOCKS.name,
                    argumentsJson =
                        """{"artifactId":"art-exec-1","blocks":[{"type":"paragraph","text":"Valid"}],"isComplete":false}""",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                )

            val result = cut.execute(request)

            assertTrue(result.resultJson.contains("\"status\":\"success\""), "FAAL-RC-04 status")
        }

    @Test
    fun `document json encryption uses LibraryItemEntity documentJson AAD binding`() =
        runTest {
            val itemDao = LocalFakeLibraryItemDao()
            val encSvc = FakeLocalDataEncryptionService()
            val cut =
                ArtifactToolExecutor(
                    libraryItemDao = itemDao,
                    artifactBlockEmbeddingDao = LocalFakeArtifactBlockEmbeddingDao(),
                    embeddingDao = FakeEmbeddingDao(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    documentValidation = documentValidation,
                    healer = testSensitiveSelfHealer(encSvc),
                    externalScope = TestScope(),
                    newArtifactDocumentId = { "doc-7" },
                )
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    assistantMessageId = MessageId("assistant-123"),
                    toolName = ToolDefinition.START_ARTIFACT.name,
                    argumentsJson = """{"title":"Report"}""",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                )
            cut.execute(request)
            assertEquals(
                "LibraryItemEntity|documentJson|doc-7",
                encSvc.lastEncryptAad!!.toString(StandardCharsets.UTF_8),
            )
        }

    @Test
    fun `append_blocks returns error result for non-docgen studio media item`() =
        runTest {
            val itemDao = LocalFakeLibraryItemDao()
            itemDao.insertItem(
                LibraryItemEntity(
                    id = "media-1",
                    title = "Photo",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    sourceKind = "STUDIO_MEDIA",
                    localUri = "file:///photo.png",
                ),
            )
            val cut =
                ArtifactToolExecutor(
                    libraryItemDao = itemDao,
                    artifactBlockEmbeddingDao = LocalFakeArtifactBlockEmbeddingDao(),
                    embeddingDao = FakeEmbeddingDao(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    documentValidation = documentValidation,
                    healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
                    externalScope = TestScope(),
                    newArtifactDocumentId = { "unused" },
                )
            val request =
                ToolCallRequest(
                    chatId = ChatId("chat-123"),
                    userMessageId = MessageId("msg-123"),
                    assistantMessageId = MessageId("assistant-123"),
                    toolName = ToolDefinition.APPEND_BLOCKS.name,
                    argumentsJson = """{"artifactId":"media-1","blocks":[{"type":"paragraph","text":"Hi"}],"isComplete":false}""",
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                )

            val result = cut.execute(request)

            assertTrue(result.resultJson.contains("\"status\":\"error\""), "got ${result.resultJson}")
            assertTrue(itemDao.updatedItems.isEmpty())
        }

    private class LocalFakeLibraryItemDao : LibraryItemDao {
        val itemsById = LinkedHashMap<String, LibraryItemEntity>()
        val insertedItems = mutableListOf<LibraryItemEntity>()
        val updatedItems = mutableListOf<LibraryItemEntity>()

        override fun observeItems(segment: String?): Flow<List<LibraryItemEntity>> = emptyFlow()

        override fun observeItemsInFolder(
            segment: String,
            folderId: String?,
        ): Flow<List<LibraryItemEntity>> = emptyFlow()

        override fun observeDocgenItemsByChatId(chatId: ChatId): Flow<List<LibraryItemEntity>> = emptyFlow()

        override fun observeDocgenItemsByMessageId(messageId: MessageId): Flow<List<LibraryItemEntity>> = emptyFlow()

        override suspend fun getItemById(id: String): LibraryItemEntity? = itemsById[id]

        override suspend fun findBySessionAndContentHash(
            sessionId: String,
            contentHash: String,
        ): LibraryItemEntity? = null

        override suspend fun insertItem(item: LibraryItemEntity) {
            insertedItems += item
            itemsById[item.id] = item
        }

        override suspend fun updateItem(item: LibraryItemEntity) {
            updatedItems += item
            itemsById[item.id] = item
        }

        override suspend fun getAllActiveIdsBySegment(segment: String): List<String> = emptyList()

        override suspend fun getAllActiveIdsBySegmentAndSource(
            segment: String,
            sourceKind: String,
        ): List<String> = emptyList()
    }

    private class LocalFakeArtifactBlockEmbeddingDao : ArtifactBlockEmbeddingDao {
        override suspend fun deleteBlockEmbedding(query: SupportSQLiteQuery): Int = 0

        override suspend fun insertBlockEmbedding(query: SupportSQLiteQuery): Long = 0L

        override suspend fun searchSimilarBlocks(query: SupportSQLiteQuery): List<String> = emptyList()
    }
}
