package com.browntowndev.enclave.core.infrastructure.data.toolsearch

import com.browntowndev.enclave.core.infrastructure.toolsearch.ToolSearchResolverCore

import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import com.browntowndev.enclave.domain.search.ToolBm25Index
import com.browntowndev.enclave.domain.search.ToolCosineSimilarity
import com.browntowndev.enclave.domain.search.toSearchDocument
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue

/**
 * Shared tool-search battery harness (ENC-396/ENC-975): builds the BM25 +
 * embedding snapshot over [definitions] once and resolves queries through
 * the real [ToolSearchResolverCore] at the shipped thresholds. Batteries
 * keep only catalog setup (which definitions go in) and their case tables.
 */
internal class ToolSearchBatteryHarness(
    private val definitions: List<ToolDefinition>,
) {
    private val resolver = ToolSearchResolverCore()

    val catalog = definitions.map { it.catalogEntry() }
    private val documents = catalog.map { it.toSearchDocument() }
    private val embeddingsByToolName =
        definitions.mapIndexed { index, definition -> definition.name to unitVector(index) }.toMap()

    fun snapshot(): ToolSearchIndexSnapshot =
        ToolSearchIndexSnapshot(
            documents = documents,
            bm25 = ToolBm25Index.build(documents),
            embeddingsByToolName = embeddingsByToolName,
        )

    fun unitVector(dim: Int): FloatArray {
        val vector = FloatArray(ToolSearchThresholds.EMBEDDING_DIMENSION)
        vector[dim] = 1.0f
        return ToolCosineSimilarity.l2Normalize(vector)
    }

    /** Unit embedding aligned with [toolName]'s slot in [definitions]. */
    fun embeddingFor(toolName: String): FloatArray = unitVector(definitions.indexOfFirst { it.name == toolName })

    suspend fun resolve(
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

    fun firstMatchName(json: JsonObject): String? =
        json["matches"]
            ?.jsonArray
            ?.firstOrNull()
            ?.jsonObject
            ?.get("name")
            ?.jsonPrimitive
            ?.content

    fun activatedNames(json: JsonObject): List<String> =
        json["activated_tools"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }

    /** BM25 battery: [query] must resolve to [expected] without embedding fallback. */
    suspend fun assertBm25Activates(
        query: String,
        expected: String,
    ) {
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

    suspend fun assertBm25Cases(cases: List<Pair<String, String>>) {
        cases.forEach { (query, expected) -> assertBm25Activates(query, expected) }
    }

    /** Embedding battery: [query] must resolve to [expected] via the aligned embedding. */
    suspend fun assertEmbeddingActivates(
        query: String,
        expected: String,
    ) {
        val embeddingEngine = FakeEmbeddingEngine()
        embeddingEngine.embeddingsByText[query] = embeddingFor(expected)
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

    suspend fun assertEmbeddingCases(cases: List<Pair<String, String>>) {
        cases.forEach { (query, expected) -> assertEmbeddingActivates(query, expected) }
    }
}
