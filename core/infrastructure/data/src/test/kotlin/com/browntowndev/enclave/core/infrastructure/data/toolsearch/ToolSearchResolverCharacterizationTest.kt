package com.browntowndev.enclave.core.infrastructure.data.toolsearch

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.usecase.chat.ToolSearchTestFixtures
import com.browntowndev.enclave.core.infrastructure.toolsearch.ToolSearchResolverCore
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchDocument
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.search.ToolBm25Index
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization pins for [ToolSearchResolverCore] behavior the existing
 * suite is silent on (ENC-792 slice 5b). Written before the resolver core
 * was extracted to `:core:infrastructure:toolsearch` and shared with
 * `FakeToolSearchResolverPort`; they must stay green across that move so
 * the shared path keeps production semantics.
 */
@Tag("characterization")
class ToolSearchResolverCharacterizationTest {
    private val resolver = ToolSearchResolverCore()

    private suspend fun resolve(
        query: String,
        limit: Int = 5,
        embeddingEngine: EmbeddingEnginePort = FakeEmbeddingEngine(),
        searchIndex: ToolSearchIndexSnapshot = ToolSearchTestFixtures.searchIndex(),
        activeTools: List<ToolDefinition> = listOf(ToolDefinition.SEARCH_TOOLS),
        strategy: ToolCallStrategy = ToolCallStrategy.JSON_XML_ENVELOPE,
    ) = resolver.resolve(
        query = query,
        limit = limit,
        toolCatalog = ToolSearchTestFixtures.bm25Catalog,
        activeTools = activeTools,
        searchIndex = searchIndex,
        embeddingEngine = embeddingEngine,
        strategy = strategy,
    )

    @Test
    fun `whitespace padded query is trimmed before search and in payload`() =
        runTest {
            val result = resolve(query = "  append_sections  ")
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertEquals("append_sections", json["query"]?.jsonPrimitive?.content)
            assertEquals(listOf("append_sections"), result.activatedToolNames)
        }

    @Test
    fun `limit of zero is coerced to a single match`() =
        runTest {
            val result = resolve(query = "append_sections", limit = 0)
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertEquals(1, json["matches"]?.jsonArray?.size)
            assertEquals(listOf("append_sections"), result.activatedToolNames)
        }

    @Test
    fun `limit above the maximum is coerced instead of erroring`() =
        runTest {
            val atMax = resolve(query = "append_sections", limit = 10)
            val aboveMax = resolve(query = "append_sections", limit = 100)

            assertEquals(atMax.resultJson, aboveMax.resultJson)
            assertEquals(atMax.activatedToolNames, aboveMax.activatedToolNames)
        }

    @Test
    fun `bm25 match for a tool missing from the catalog is reported but not activated`() =
        runTest {
            val ghostDocument =
                ToolSearchDocument(
                    toolName = "ghost_tool",
                    searchableText = "ghost_tool apparition phantom ghost_tool apparition phantom",
                )
            val documents = ToolSearchTestFixtures.bm25Documents() + ghostDocument
            val index =
                ToolSearchIndexSnapshot(
                    documents = documents,
                    bm25 = ToolBm25Index.build(documents),
                    embeddingsByToolName = emptyMap(),
                )

            val result = resolve(query = "ghost_tool apparition phantom", searchIndex = index)
            val json = Json.parseToJsonElement(result.resultJson).jsonObject
            val matchNames =
                json["matches"]?.jsonArray?.map { it.jsonObject["name"]?.jsonPrimitive?.content }

            assertTrue(matchNames.orEmpty().contains("ghost_tool"), "matches=$matchNames")
            assertEquals(emptyList<String>(), result.activatedToolNames)
            assertEquals(0, json["tools"]?.jsonArray?.size)
        }
}
