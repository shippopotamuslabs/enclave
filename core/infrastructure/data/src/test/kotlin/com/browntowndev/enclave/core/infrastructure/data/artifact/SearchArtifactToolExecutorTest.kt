package com.browntowndev.enclave.core.infrastructure.data.artifact

import androidx.sqlite.db.SupportSQLiteQuery
import com.browntowndev.enclave.core.infrastructure.data.local.ArtifactBlockEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.repository.testSensitiveSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.CryptoAtRestEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.SearchArtifactParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets

class SearchArtifactToolExecutorTest {
    private val enc = CryptoAtRestEncryptionService.ENVELOPE_PREFIX

    private val libraryItemDao = LocalFakeLibraryItemDao()
    private val embeddingDao = LocalFakeArtifactBlockEmbeddingDao()
    private val embeddingEngine = FakeEmbeddingEngine()
    private val encFake = FakeLocalDataEncryptionService()
    private val executor =
        SearchArtifactToolExecutor(
            libraryItemDao = libraryItemDao,
            artifactBlockEmbeddingDao = embeddingDao,
            embeddingEngine = embeddingEngine,
            healer = testSensitiveSelfHealer(encFake),
        )

    @Test
    fun `execute decrypts stored document JSON before searching blocks`() =
        runTest {
            embeddingEngine.embeddingsByText["find greeting"] = floatArrayOf(0.1f, 0.2f)
            embeddingDao.searchSimilarBlocksResult = listOf("artifact-1_0")
            libraryItemDao.itemsById["artifact-1"] =
                LibraryItemEntity(
                    id = "artifact-1",
                    messageId = MessageId("assistant-1"),
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    documentJson = """$enc{"version":"1.0","metadata":{"title":"T"},"blocks":[{"type":"paragraph","text":"hi"}]}""",
                    title = "${enc}T",
                )

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = ToolDefinition.SEARCH_CURRENT_ARTIFACT.name,
                        argumentsJson =
                            ToolArgumentsCodec.encode(
                                SearchArtifactParams(
                                    artifactId = "artifact-1",
                                    query = "find greeting",
                                ),
                            ),
                        provider = "test",
                        modelType = ModelType.DEFAULT,
                    ),
                )

            assertTrue(result.resultJson.contains("\"status\":\"success\""))
            assertTrue(result.resultJson.contains("\"text\":\"hi\""))
            assertEquals(
                "LibraryItemEntity|documentJson|artifact-1",
                encFake.lastDecryptAad!!.toString(StandardCharsets.UTF_8),
            )
        }

    @Test
    fun `execute rejects artifact id with sql injection characters`() =
        runTest {
            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = ToolDefinition.SEARCH_CURRENT_ARTIFACT.name,
                        argumentsJson =
                            ToolArgumentsCodec.encode(
                                SearchArtifactParams(
                                    artifactId = "' OR '1'='1",
                                    query = "needle",
                                ),
                            ),
                        provider = "test",
                        modelType = ModelType.DEFAULT,
                    ),
                )

            assertTrue(result.resultJson.contains("\"status\":\"error\""))
            assertTrue(result.resultJson.contains("Invalid artifactId"))
            assertTrue(embeddingDao.searchSimilarBlocksQueries.isEmpty())
            assertTrue(embeddingEngine.queries.isEmpty())
        }

    @Test
    fun `execute uses parameterized sql for vector search`() =
        runTest {
            embeddingEngine.embeddingsByText["find greeting"] = floatArrayOf(0.1f, 0.2f)
            embeddingDao.searchSimilarBlocksResult = emptyList()

            executor.execute(
                ToolCallRequest(
                    toolName = ToolDefinition.SEARCH_CURRENT_ARTIFACT.name,
                    argumentsJson =
                        ToolArgumentsCodec.encode(
                            SearchArtifactParams(
                                artifactId = "artifact-1",
                                query = "find greeting",
                            ),
                        ),
                    provider = "test",
                    modelType = ModelType.DEFAULT,
                ),
            )

            val sql = embeddingDao.searchSimilarBlocksQueries.single().sql
            assertTrue(sql.contains("id LIKE ?"))
            assertTrue(sql.contains("vector MATCH ?"))
            assertFalse(sql.contains("artifact-1"))
            assertFalse(sql.contains("[0.1,0.2]"))
        }

    private class LocalFakeLibraryItemDao : LibraryItemDao {
        val itemsById = LinkedHashMap<String, LibraryItemEntity>()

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
            itemsById[item.id] = item
        }

        override suspend fun updateItem(item: LibraryItemEntity) {
            itemsById[item.id] = item
        }

        override suspend fun getAllActiveIdsBySegment(segment: String): List<String> = emptyList()

        override suspend fun getAllActiveIdsBySegmentAndSource(
            segment: String,
            sourceKind: String,
        ): List<String> = emptyList()
    }

    private class LocalFakeArtifactBlockEmbeddingDao : ArtifactBlockEmbeddingDao {
        var searchSimilarBlocksResult: List<String> = emptyList()
        val searchSimilarBlocksQueries = mutableListOf<SupportSQLiteQuery>()

        override suspend fun deleteBlockEmbedding(query: SupportSQLiteQuery): Int = 0

        override suspend fun insertBlockEmbedding(query: SupportSQLiteQuery): Long = 0L

        override suspend fun searchSimilarBlocks(query: SupportSQLiteQuery): List<String> {
            searchSimilarBlocksQueries += query
            return searchSimilarBlocksResult
        }
    }
}
