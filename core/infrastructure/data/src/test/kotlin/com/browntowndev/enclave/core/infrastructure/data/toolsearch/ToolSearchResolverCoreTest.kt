package com.browntowndev.enclave.core.infrastructure.data.toolsearch

import com.browntowndev.enclave.application.usecase.chat.ToolSearchTestFixtures
import com.browntowndev.enclave.core.infrastructure.toolsearch.ToolSearchResolverCore
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchDocument
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import com.browntowndev.enclave.domain.search.ToolBm25Index
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolSearchResolverCoreTest {
    private val resolver = ToolSearchResolverCore()

    @Test
    fun `TSD-04 resolver BM25 ranks append_sections for name-like query without embedding`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "append_sections",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject
            val matches = json["matches"]?.jsonArray.orEmpty()

            assertAll(
                { assertEquals("ok", json["status"]?.jsonPrimitive?.content) },
                {
                    assertEquals(
                        "append_sections",
                        matches
                            .first()
                            .jsonObject["name"]
                            ?.jsonPrimitive
                            ?.content,
                    )
                },
                {
                    assertEquals(
                        "bm25",
                        matches
                            .first()
                            .jsonObject["match_method"]
                            ?.jsonPrimitive
                            ?.content,
                    )
                },
                { assertTrue(embeddingEngine.queries.isEmpty()) },
            )
        }

    @Test
    fun `TSD-07 embedding fallback activates when BM25 returns no hits`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            embeddingEngine.embeddingsByText["document writing"] =
                ToolSearchTestFixtures.queryEmbeddingDocumentWriting()

            val result =
                resolver.resolve(
                    query = "document writing",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject
            val matches = json["matches"]?.jsonArray.orEmpty()

            assertAll(
                { assertEquals(listOf("document writing"), embeddingEngine.queries) },
                {
                    assertEquals(
                        "append_sections",
                        matches
                            .first()
                            .jsonObject["name"]
                            ?.jsonPrimitive
                            ?.content,
                    )
                },
                {
                    assertEquals(
                        "embedding",
                        matches
                            .first()
                            .jsonObject["match_method"]
                            ?.jsonPrimitive
                            ?.content,
                    )
                },
                { assertEquals(listOf("append_sections"), result.activatedToolNames) },
            )
        }

    @Test
    fun `TSD-09 search_tools populates activatedToolNames for deferred tool`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "append_sections",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools =
                        listOf(
                            ToolDefinition.SEARCH_TOOLS,
                            ToolDefinition.WEB_SEARCH,
                            ToolDefinition.WEB_EXTRACT,
                        ),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertAll(
                { assertEquals("ok", json["status"]?.jsonPrimitive?.content) },
                { assertEquals(listOf("append_sections"), result.activatedToolNames) },
                {
                    assertEquals(
                        listOf("append_sections"),
                        json["activated_tools"]?.jsonArray?.map { it.jsonPrimitive.content },
                    )
                },
            )
        }

    @Test
    fun `TSD-10 success payload exposes ranked compact matches`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "append_sections",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject
            val match = json["matches"]?.jsonArray?.first()?.jsonObject
            val tool = json["tools"]?.jsonArray?.first()?.jsonObject

            assertAll(
                { assertEquals("append_sections", match?.get("name")?.jsonPrimitive?.content) },
                { assertEquals("bm25", match?.get("match_method")?.jsonPrimitive?.content) },
                {
                    assertTrue(
                        (
                            match
                                ?.get("score")
                                ?.jsonPrimitive
                                ?.content
                                ?.toDouble() ?: 0.0
                        ) > 0.0,
                    )
                },
                { assertEquals("append_sections", tool?.get("name")?.jsonPrimitive?.content) },
                {
                    assertTrue(
                        tool
                            ?.get("parameters")
                            ?.jsonObject
                            ?.isEmpty() == true,
                    )
                },
            )
        }

    @Test
    fun `TSD-15 already active tool is reported not re-activated`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "read_context_reference",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS, ToolDefinition.READ_CONTEXT_REFERENCE),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertAll(
                { assertEquals(emptyList<String>(), result.activatedToolNames) },
                {
                    assertEquals(
                        listOf("read_context_reference"),
                        json["already_active_tools"]?.jsonArray?.map { it.jsonPrimitive.content },
                    )
                },
                {
                    assertEquals(
                        emptyList<String>(),
                        json["activated_tools"]?.jsonArray?.map { it.jsonPrimitive.content },
                    )
                },
                { assertEquals(0, json["tools"]?.jsonArray?.size ?: 0) },
            )
        }

    @Test
    fun `TSD-17 empty query returns exact error payload`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "   ",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertAll(
                { assertEquals("error", json["status"]?.jsonPrimitive?.content) },
                {
                    assertEquals(
                        ToolSearchThresholds.EMPTY_QUERY_ERROR_MESSAGE,
                        json["message"]?.jsonPrimitive?.content,
                    )
                },
                { assertEquals(emptyList<String>(), result.activatedToolNames) },
                { assertTrue(embeddingEngine.queries.isEmpty()) },
            )
        }

    @Test
    fun `TSD-18 no matches returns ok with empty arrays`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            embeddingEngine.embeddingsByText["unrelated quantum"] =
                ToolSearchTestFixtures.queryEmbeddingUnrelatedQuantum()

            val result =
                resolver.resolve(
                    query = "unrelated quantum",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertAll(
                { assertEquals("ok", json["status"]?.jsonPrimitive?.content) },
                { assertEquals(0, json["matches"]?.jsonArray?.size ?: 0) },
                { assertEquals(0, json["activated_tools"]?.jsonArray?.size ?: 0) },
                { assertEquals(emptyList<String>(), result.activatedToolNames) },
            )
        }

    @Test
    fun `TSD-19 sub-threshold embedding does not activate`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            embeddingEngine.embeddingsByText["unrelated quantum"] =
                ToolSearchTestFixtures.queryEmbeddingUnrelatedQuantum()

            val result =
                resolver.resolve(
                    query = "unrelated quantum",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )

            assertAll(
                { assertEquals(listOf("unrelated quantum"), embeddingEngine.queries) },
                { assertEquals(emptyList<String>(), result.activatedToolNames) },
                {
                    assertEquals(
                        0,
                        Json
                            .parseToJsonElement(result.resultJson)
                            .jsonObject["matches"]
                            ?.jsonArray
                            ?.size ?: 0,
                    )
                },
            )
        }

    @Test
    fun `TSD-08 embedding fallback runs when top BM25 score is below tau_bm25`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            embeddingEngine.embeddingsByText["doc"] =
                ToolSearchTestFixtures.queryEmbeddingDocumentWriting()

            val result =
                resolver.resolve(
                    query = "doc",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertAll(
                { assertEquals(listOf("doc"), embeddingEngine.queries) },
                {
                    assertEquals(
                        "embedding",
                        json["matches"]
                            ?.jsonArray
                            ?.first()
                            ?.jsonObject
                            ?.get("match_method")
                            ?.jsonPrimitive
                            ?.content,
                    )
                },
            )
        }

    @Test
    fun `TSD-25 limit parameter caps matches and activations`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            embeddingEngine.uniformEmbedding = ToolSearchTestFixtures.genericTestEmbedding()
            val result =
                resolver.resolve(
                    query = "search",
                    limit = 1,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertAll(
                { assertEquals(1, json["matches"]?.jsonArray?.size ?: 0) },
                { assertTrue(result.activatedToolNames.size <= 1) },
            )
        }

    @Test
    fun `TSD-24 duplicate activation names dedupe in first-seen order`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "append_sections append_sections",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )

            assertEquals(listOf("append_sections"), result.activatedToolNames)
        }

    @Test
    fun `LiteRT strategy excludes tools without native providers`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            embeddingEngine.uniformEmbedding =
                ToolSearchTestFixtures.controlledEmbeddingMap()["read_context_reference"]!!
            val result =
                resolver.resolve(
                    query = "read_context_reference",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.LITE_RT_NATIVE,
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertAll(
                { assertTrue(result.activatedToolNames.isEmpty()) },
                { assertTrue(json["matches"]?.jsonArray.orEmpty().isEmpty()) },
            )
        }

    @Test
    fun `MUT-04 embedding fallback skipped when BM25 top score meets threshold`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "append_sections",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject
            val topScore =
                json["matches"]
                    ?.jsonArray
                    ?.firstOrNull()
                    ?.jsonObject
                    ?.get("score")
                    ?.jsonPrimitive
                    ?.content
                    ?.toDouble() ?: 0.0

            assertAll(
                { assertTrue(topScore >= ToolSearchThresholds.TAU_BM25) },
                { assertTrue(embeddingEngine.queries.isEmpty()) },
                {
                    assertEquals(
                        "bm25",
                        json["matches"]
                            ?.jsonArray
                            ?.first()
                            ?.jsonObject
                            ?.get("match_method")
                            ?.jsonPrimitive
                            ?.content,
                    )
                },
            )
        }

    @Test
    fun `CAC-03 coding capability query activates start_coding_session`() =
        runTest {
            val codingDefinitions = ToolDefinition.CODING_TOOLS
            val catalog = (listOf(ToolDefinition.SEARCH_TOOLS) + codingDefinitions).map { it.catalogEntry() }
            val documents =
                catalog.map { entry ->
                    ToolSearchDocument(
                        toolName = entry.name,
                        searchableText =
                            listOf(entry.name, entry.description, entry.categoryTags.joinToString(" "))
                                .joinToString(" ")
                                .lowercase(),
                    )
                }
            val index =
                ToolSearchIndexSnapshot(
                    documents = documents,
                    bm25 = ToolBm25Index.build(documents),
                    embeddingsByToolName = emptyMap(),
                )

            val result =
                resolver.resolve(
                    query = "start a coding session in a remote sandbox environment and run commands",
                    limit = 5,
                    toolCatalog = catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = index,
                    embeddingEngine = FakeEmbeddingEngine(),
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )

            assertTrue(
                result.activatedToolNames.contains("start_coding_session"),
                "activated=${result.activatedToolNames} json=${result.resultJson}",
            )
        }

    @Test
    fun `exact payload - BM25 match for synthetic deferred tool`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "append_sections",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )

            assertEquals(
                """{"status":"ok","query":"append_sections","matches":[{"name":"append_sections","description":"Add sections to the in-progress PDF/Word document","score":2.3911600854474577,"match_method":"bm25"}],"activated_tools":["append_sections"],"already_active_tools":[],"tools":[{"name":"append_sections","description":"Add sections to the in-progress PDF/Word document","parameters":{}}]}""",
                result.resultJson,
            )
        }

    @Test
    fun `exact payload - embedding fallback match`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            embeddingEngine.embeddingsByText["document writing"] =
                ToolSearchTestFixtures.queryEmbeddingDocumentWriting()
            val result =
                resolver.resolve(
                    query = "document writing",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )

            assertEquals(
                """{"status":"ok","query":"document writing","matches":[{"name":"append_sections","description":"Add sections to the in-progress PDF/Word document","score":1.0,"match_method":"embedding"}],"activated_tools":["append_sections"],"already_active_tools":[],"tools":[{"name":"append_sections","description":"Add sections to the in-progress PDF/Word document","parameters":{}}]}""",
                result.resultJson,
            )
        }

    @Test
    fun `exact payload - already active tool is not re-activated`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "read_context_reference",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS, ToolDefinition.READ_CONTEXT_REFERENCE),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )

            assertEquals(
                """{"status":"ok","query":"read_context_reference","matches":[{"name":"read_context_reference","description":"Retrieve the full content of a context reference","score":3.958295093052786,"match_method":"bm25"}],"activated_tools":[],"already_active_tools":["read_context_reference"],"tools":[]}""",
                result.resultJson,
            )
        }

    @Test
    fun `exact payload - empty query error`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "   ",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )

            assertEquals(
                """{"status":"error","message":"tool_discovery_tool requires a non-empty capability description.","query":"","matches":[],"activated_tools":[],"already_active_tools":[],"tools":[]}""",
                result.resultJson,
            )
        }

    @Test
    fun `exact payload - LiteRT strategy filters non-callable tool`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            embeddingEngine.uniformEmbedding =
                ToolSearchTestFixtures.controlledEmbeddingMap()["read_context_reference"]!!
            val result =
                resolver.resolve(
                    query = "read_context_reference",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.LITE_RT_NATIVE,
                )

            assertEquals(
                """{"status":"ok","query":"read_context_reference","matches":[],"activated_tools":[],"already_active_tools":[],"tools":[]}""",
                result.resultJson,
            )
        }

    @Test
    fun `exact payload - LiteRT strategy emits native call example for callable tool`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "search_chat_history",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.LITE_RT_NATIVE,
                )

            assertEquals(
                """{"status":"ok","query":"search_chat_history","matches":[{"name":"search_chat_history","description":"Search and search through the user's past conversation search history","score":3.8322733114519254,"match_method":"bm25"}],"activated_tools":["search_chat_history"],"already_active_tools":[],"tools":[{"name":"search_chat_history","description":"Search and search through the user's past conversation search history","parameters":{"type":"object","properties":{"queries":{"description":"Search queries to find relevant messages across all past conversations. Provide multiple variants (e.g. synonyms, alternate phrasings, related terms) to maximize recall. Any match across any query is returned.","type":"array","items":{"type":"string"}},"query":{"description":"Deprecated: Use queries array instead. Single search query to find relevant messages.","type":"string"}},"required":["queries"]},"call_example":"call:search_chat_history{queries: <|\"|>...<|\"|>, query: <|\"|>...<|\"|>}"}]}""",
                result.resultJson,
            )
        }
}
