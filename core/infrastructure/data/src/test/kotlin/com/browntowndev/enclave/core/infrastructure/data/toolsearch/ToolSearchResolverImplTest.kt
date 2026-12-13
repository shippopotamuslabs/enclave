package com.browntowndev.enclave.core.infrastructure.data.toolsearch

import com.browntowndev.enclave.application.usecase.chat.ToolSearchTestFixtures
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

class ToolSearchResolverImplTest {
    private val resolver = ToolSearchResolverImpl()

    @Test
    fun `TSD-04 resolver BM25 ranks append_blocks for name-like query without embedding`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "append_blocks",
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
                        "append_blocks",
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
                        "append_blocks",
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
                { assertEquals(listOf("append_blocks"), result.activatedToolNames) },
            )
        }

    @Test
    fun `TSD-09 search_tools populates activatedToolNames for deferred tool`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "append_blocks",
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
                { assertEquals(listOf("append_blocks"), result.activatedToolNames) },
                {
                    assertEquals(
                        listOf("append_blocks"),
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
                    query = "append_blocks",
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
                { assertEquals("append_blocks", match?.get("name")?.jsonPrimitive?.content) },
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
                { assertEquals("append_blocks", tool?.get("name")?.jsonPrimitive?.content) },
                {
                    assertTrue(
                        tool
                            ?.get("call_example")
                            ?.jsonPrimitive
                            ?.content
                            ?.contains("append_blocks") == true,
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
                    query = "append_blocks",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS, ToolDefinition.APPEND_BLOCKS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertAll(
                { assertEquals(emptyList<String>(), result.activatedToolNames) },
                {
                    assertEquals(
                        listOf("append_blocks"),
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
                    query = "append_blocks append_blocks",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )

            assertEquals(listOf("append_blocks"), result.activatedToolNames)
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
                    query = "append_blocks",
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
            val codingDefinitions =
                listOf(
                    ToolDefinition.START_CODING_SESSION,
                    ToolDefinition.RUN_COMMAND,
                    ToolDefinition.READ_FILE,
                    ToolDefinition.WRITE_FILE,
                    ToolDefinition.EDIT_FILE,
                    ToolDefinition.LIST_PROCESSES,
                    ToolDefinition.READ_PROCESS_LOG,
                    ToolDefinition.KILL_PROCESS,
                    ToolDefinition.CODING_SESSION_STATUS,
                    ToolDefinition.SET_CODING_TODOS,
                    ToolDefinition.STOP_CODING_SESSION,
                )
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
    fun `exact payload - BM25 match with envelope call example`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "append_blocks",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )

            assertEquals(
                """{"status":"ok","query":"append_blocks","matches":[{"name":"append_blocks","description":"Add content to the in-progress PDF/Word document","score":2.025394702970063,"match_method":"bm25"}],"activated_tools":["append_blocks"],"already_active_tools":[],"tools":[{"name":"append_blocks","description":"Add content to the in-progress PDF/Word document","parameters":{"type":"object","properties":{"artifactId":{"description":"The ID of the artifact to append blocks to.","type":"string"},"blocks":{"description":"A list of document blocks to append. Each block must follow the Document JSON Schema.","type":"array","items":{"type":"object"}},"isComplete":{"description":"Set to true if this is the final set of blocks for the document.","type":"boolean"}},"required":["artifactId","blocks","isComplete"]},"call_example":"<tool_call>{\"name\":\"append_blocks\",\"arguments\":{\"artifactId\":\"...\",\"blocks\":[{\"type\":\"paragraph\",\"text\":\"...\"}],\"isComplete\":false}}</tool_call>"}]}""",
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
                """{"status":"ok","query":"document writing","matches":[{"name":"append_blocks","description":"Add content to the in-progress PDF/Word document","score":1.0,"match_method":"embedding"}],"activated_tools":["append_blocks"],"already_active_tools":[],"tools":[{"name":"append_blocks","description":"Add content to the in-progress PDF/Word document","parameters":{"type":"object","properties":{"artifactId":{"description":"The ID of the artifact to append blocks to.","type":"string"},"blocks":{"description":"A list of document blocks to append. Each block must follow the Document JSON Schema.","type":"array","items":{"type":"object"}},"isComplete":{"description":"Set to true if this is the final set of blocks for the document.","type":"boolean"}},"required":["artifactId","blocks","isComplete"]},"call_example":"<tool_call>{\"name\":\"append_blocks\",\"arguments\":{\"artifactId\":\"...\",\"blocks\":[{\"type\":\"paragraph\",\"text\":\"...\"}],\"isComplete\":false}}</tool_call>"}]}""",
                result.resultJson,
            )
        }

    @Test
    fun `exact payload - already active tool is not re-activated`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val result =
                resolver.resolve(
                    query = "append_blocks",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS, ToolDefinition.APPEND_BLOCKS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                )

            assertEquals(
                """{"status":"ok","query":"append_blocks","matches":[{"name":"append_blocks","description":"Add content to the in-progress PDF/Word document","score":2.025394702970063,"match_method":"bm25"}],"activated_tools":[],"already_active_tools":["append_blocks"],"tools":[]}""",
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
                    query = "append_blocks",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = ToolSearchTestFixtures.searchIndex(),
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.LITE_RT_NATIVE,
                )

            assertEquals(
                """{"status":"ok","query":"append_blocks","matches":[{"name":"append_blocks","description":"Add content to the in-progress PDF/Word document","score":2.025394702970063,"match_method":"bm25"}],"activated_tools":["append_blocks"],"already_active_tools":[],"tools":[{"name":"append_blocks","description":"Add content to the in-progress PDF/Word document","parameters":{"type":"object","properties":{"artifactId":{"description":"The ID of the artifact to append blocks to.","type":"string"},"blocks":{"description":"A list of document blocks to append. Each block must follow the Document JSON Schema.","type":"array","items":{"type":"object"}},"isComplete":{"description":"Set to true if this is the final set of blocks for the document.","type":"boolean"}},"required":["artifactId","blocks","isComplete"]},"call_example":"call:append_blocks{artifactId: <|\"|>...<|\"|>, blocks: <|\"|>[{\"type\":\"paragraph\",\"text\":\"...\"}]<|\"|>, isComplete: false}"}]}""",
                result.resultJson,
            )
        }
}
