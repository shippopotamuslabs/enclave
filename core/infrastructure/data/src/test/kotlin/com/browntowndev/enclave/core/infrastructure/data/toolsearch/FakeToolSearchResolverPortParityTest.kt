package com.browntowndev.enclave.core.infrastructure.data.toolsearch

import com.browntowndev.enclave.application.usecase.chat.ToolSearchTestFixtures
import com.browntowndev.enclave.core.infrastructure.toolsearch.ToolSearchResolverCore
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Parity spec for `FakeToolSearchResolverPort` (ENC-792 slice 5b): apart
 * from its scripting surface (`resultOverride`, `failure`, `queries`), the
 * fake must produce exactly what the production resolver produces for the
 * same inputs, because both delegate to the shared
 * `ToolSearchResolverCore`. Before the extraction the fake ran a simplified
 * exact-name-only search with a hard-coded score and diverged from
 * production in ranking, embedding fallback, limit handling, and LiteRT
 * strategy filtering; these cases pin the production behavior for both.
 */
class FakeToolSearchResolverPortParityTest {
    private val production = ToolSearchResolverCore()
    private val fake = FakeToolSearchResolverPort()

    private suspend fun assertParity(
        query: String,
        limit: Int = 5,
        activeTools: List<ToolDefinition> = listOf(ToolDefinition.SEARCH_TOOLS),
        strategy: ToolCallStrategy = ToolCallStrategy.JSON_XML_ENVELOPE,
        scriptEmbeddings: FakeEmbeddingEngine.() -> Unit = {},
    ) {
        val productionResult: ToolSearchResult =
            production.resolve(
                query = query,
                limit = limit,
                toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                activeTools = activeTools,
                searchIndex = ToolSearchTestFixtures.searchIndex(),
                embeddingEngine = FakeEmbeddingEngine().apply(scriptEmbeddings),
                strategy = strategy,
            )
        val fakeResult: ToolSearchResult =
            fake.resolve(
                query = query,
                limit = limit,
                toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                activeTools = activeTools,
                searchIndex = ToolSearchTestFixtures.searchIndex(),
                embeddingEngine = FakeEmbeddingEngine().apply(scriptEmbeddings),
                strategy = strategy,
            )

        assertEquals(productionResult.resultJson, fakeResult.resultJson)
        assertEquals(productionResult.activatedToolNames, fakeResult.activatedToolNames)
        assertEquals(listOf(query.trim()), fake.queries)
    }

    @Test
    fun `exact name query matches production`() =
        runTest {
            assertParity(query = "append_sections")
        }

    @Test
    fun `embedding fallback query matches production`() =
        runTest {
            assertParity(query = "document writing") {
                embeddingsByText["document writing"] =
                    ToolSearchTestFixtures.queryEmbeddingDocumentWriting()
            }
        }

    @Test
    fun `empty query matches production`() =
        runTest {
            assertParity(query = "   ")
        }

    @Test
    fun `already active tool matches production`() =
        runTest {
            assertParity(
                query = "read_context_reference",
                activeTools = listOf(ToolDefinition.SEARCH_TOOLS, ToolDefinition.READ_CONTEXT_REFERENCE),
            )
        }

    @Test
    fun `no match query matches production`() =
        runTest {
            assertParity(query = "unrelated quantum") {
                embeddingsByText["unrelated quantum"] =
                    ToolSearchTestFixtures.queryEmbeddingUnrelatedQuantum()
            }
        }

    @Test
    fun `LiteRT strategy filtering matches production`() =
        runTest {
            assertParity(
                query = "read_context_reference",
                strategy = ToolCallStrategy.LITE_RT_NATIVE,
            ) {
                uniformEmbedding = ToolSearchTestFixtures.controlledEmbeddingMap()["read_context_reference"]!!
            }
        }

    @Test
    fun `limit caps matches like production`() =
        runTest {
            assertParity(query = "search", limit = 1) {
                uniformEmbedding = ToolSearchTestFixtures.genericTestEmbedding()
            }
        }
}
