package com.browntowndev.enclave.core.infrastructure.data.toolsearch

import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction
import com.browntowndev.enclave.domain.search.ToolBm25Index
import com.browntowndev.enclave.domain.search.ToolCosineSimilarity
import com.browntowndev.enclave.domain.search.toSearchDocument
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-396 discovery battery: fixed capability queries through the real
 * ToolSearchResolverImpl over a coding-family catalog built from the actual
 * ToolDefinition descriptions (the same entries the preparer ships). Every
 * query must activate its expected tool at the shipped thresholds
 * (TAU_BM25 1.5 / TAU_EMBED 0.55, domain ToolSearchThresholds) — a threshold
 * change requires before/after scores recorded on ENC-396.
 */
class CacToolSearchBatteryTest {
    private val resolver = ToolSearchResolverImpl()

    private val codingDefinitions = ToolDefinition.ALL_TOOLS.filter { it.name in CODING_NAMES }
    private val catalog = codingDefinitions.map { it.catalogEntry() }
    private val documents = catalog.map { it.toSearchDocument() }
    private val embeddingsByToolName =
        codingDefinitions.mapIndexed { index, definition -> definition.name to unitVector(index) }.toMap()

    private fun snapshot(): ToolSearchIndexSnapshot =
        ToolSearchIndexSnapshot(
            documents = documents,
            bm25 = ToolBm25Index.build(documents),
            embeddingsByToolName = embeddingsByToolName,
        )

    private fun unitVector(dim: Int): FloatArray {
        val vector = FloatArray(ToolSearchThresholds.EMBEDDING_DIMENSION)
        vector[dim] = 1.0f
        return ToolCosineSimilarity.l2Normalize(vector)
    }

    private suspend fun resolve(
        query: String,
        embeddingEngine: FakeEmbeddingEngine,
    ): JsonObject =
        Json
            .parseToJsonElement(
                resolver
                    .resolve(
                        query = query,
                        limit = 5,
                        toolCatalog = catalog,
                        activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                        searchIndex = snapshot(),
                        embeddingEngine = embeddingEngine,
                        strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                    ).resultJson,
            ).jsonObject

    private fun firstMatchName(json: JsonObject): String? =
        json["matches"]
            ?.jsonArray
            ?.firstOrNull()
            ?.jsonObject
            ?.get("name")
            ?.jsonPrimitive
            ?.content

    private fun activatedNames(json: JsonObject): List<String> =
        json["activated_tools"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }

    @Test
    fun `bm25 battery queries activate the expected coding tool`() =
        runTest {
            BM25_CASES.forEach { (query, expected) ->
                val embeddingEngine = FakeEmbeddingEngine()
                val json = resolve(query, embeddingEngine)
                assertAll(
                    {
                        assertEquals(expected, firstMatchName(json), "query: " + query + " result: " + json)
                    },
                    {
                        assertTrue(
                            activatedNames(json).contains(expected),
                            "query: " + query + " activated: " + activatedNames(json),
                        )
                    },
                    {
                        assertTrue(
                            embeddingEngine.queries.isEmpty(),
                            "BM25 case fell back to embedding for query: " + query,
                        )
                    },
                )
            }
        }

    @Test
    fun `embedding battery queries activate the expected coding tool via fallback`() =
        runTest {
            EMBEDDING_CASES.forEach { (query, expected) ->
                val embeddingEngine = FakeEmbeddingEngine()
                val expectedIndex = codingDefinitions.indexOfFirst { it.name == expected }
                embeddingEngine.embeddingsByText[query] = unitVector(expectedIndex)
                val json = resolve(query, embeddingEngine)
                assertAll(
                    {
                        assertEquals(expected, firstMatchName(json), "query: " + query + " result: " + json)
                    },
                    {
                        assertTrue(
                            activatedNames(json).contains(expected),
                            "query: " + query + " activated: " + activatedNames(json),
                        )
                    },
                    { assertEquals(listOf(query), embeddingEngine.queries) },
                )
            }
        }

    private companion object {
        val CODING_NAMES = ToolDefinition.CODING_TOOL_NAME_SET

        val BM25_CASES =
            listOf(
                // ENC-974 named discovery query, shared with the prompt hint via
                // ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY — the hint sends
                // the model here first.
                ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY to ToolDefinition.START_CODING_SESSION.name,
                "run a shell command return stdout stderr exit code" to ToolDefinition.RUN_COMMAND.name,
                "read a text file from the workspace relative path" to ToolDefinition.READ_FILE.name,
                "write a text file creating or replacing its contents" to ToolDefinition.WRITE_FILE.name,
                "replace old_text with new_text exact match in a file" to ToolDefinition.EDIT_FILE.name,
                "list background processes process ids status" to ToolDefinition.LIST_PROCESSES.name,
                "read the captured output log of a background process" to ToolDefinition.READ_PROCESS_LOG.name,
                "terminate a background process by process_id" to ToolDefinition.KILL_PROCESS.name,
                "current coding session status recover after context loss" to ToolDefinition.CODING_SESSION_STATUS.name,
                "set the todo list full replacement task strings" to ToolDefinition.SET_CODING_TODOS.name,
                "stop the remote coding session tear down the sandbox" to ToolDefinition.STOP_CODING_SESSION.name,
                // ENC-971 natural phrasings (user vocabulary, BM25 at shipped thresholds)
                "use the cloud coding environment to test something" to ToolDefinition.START_CODING_SESSION.name,
                "start a session in the Enclave environment" to ToolDefinition.START_CODING_SESSION.name,
                "run a build in a sandbox" to ToolDefinition.RUN_COMMAND.name,
                "check on my remote coding session" to ToolDefinition.CODING_SESSION_STATUS.name,
            )

        val EMBEDDING_CASES =
            listOf(
                "execute instructions distantly" to ToolDefinition.RUN_COMMAND.name,
                "view a document inside the repository" to ToolDefinition.READ_FILE.name,
                "checklist items pending" to ToolDefinition.SET_CODING_TODOS.name,
            )
    }
}
