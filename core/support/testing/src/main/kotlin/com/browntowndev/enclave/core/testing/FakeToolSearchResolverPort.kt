package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolMatchMethod
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.inference.ToolSearchMatch
import com.browntowndev.enclave.domain.model.inference.ToolSearchResult
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * [ToolSearchResolverPort] fake (ENC-694). Simplified double for host-loop
 * integration tests in modules that cannot depend on
 * :core:infrastructure:data (see `ModuleDependencyTest` in
 * :core:infrastructure:inference): exact catalog-name match only, no
 * BM25/embedding ranking. Production search behavior and byte-identical
 * wire format are pinned by `ToolSearchResolverImplTest` in
 * :core:infrastructure:data. Seed [resultOverride] to script an exact
 * result, or [failure] to throw. Records every queried capability text.
 */
class FakeToolSearchResolverPort : ToolSearchResolverPort {
    val queries = mutableListOf<String>()

    /** When set, [resolve] returns this for every call (ENC-694). */
    var resultOverride: ToolSearchResult? = null

    /** When set, [resolve] throws it after recording the query (ENC-694). */
    var failure: Throwable? = null

    override suspend fun resolve(
        query: String,
        limit: Int,
        toolCatalog: List<ToolCatalogEntry>,
        activeTools: List<ToolDefinition>,
        searchIndex: ToolSearchIndexSnapshot,
        embeddingEngine: EmbeddingEnginePort,
        strategy: ToolCallStrategy,
    ): ToolSearchResult {
        val trimmedQuery = query.trim()
        queries += trimmedQuery
        failure?.let { throw it }
        resultOverride?.let { return it }
        if (trimmedQuery.isEmpty()) {
            return ToolSearchResult(
                resultJson = emptyQueryPayload(trimmedQuery),
                activatedToolNames = emptyList(),
            )
        }
        val entry = toolCatalog.firstOrNull { it.name == trimmedQuery }
            ?: return ToolSearchResult(
                resultJson = okPayload(trimmedQuery, emptyList(), emptyList(), emptyList(), toolCatalog, strategy),
                activatedToolNames = emptyList(),
            )
        val match = ToolSearchMatch(
            name = entry.name,
            description = entry.description,
            score = 1.0,
            matchMethod = ToolMatchMethod.BM25,
        )
        val isActive = activeTools.any { it.name == trimmedQuery }
        val activated = if (isActive) emptyList() else listOf(trimmedQuery)
        val alreadyActive = if (isActive) listOf(trimmedQuery) else emptyList()
        return ToolSearchResult(
            resultJson = okPayload(trimmedQuery, listOf(match), activated, alreadyActive, toolCatalog, strategy),
            activatedToolNames = activated,
        )
    }

    private fun okPayload(
        query: String,
        matches: List<ToolSearchMatch>,
        activated: List<String>,
        alreadyActive: List<String>,
        toolCatalog: List<ToolCatalogEntry>,
        strategy: ToolCallStrategy,
    ): String =
        buildJsonObject {
            put("status", "ok")
            put("query", query)
            put("matches", matches.toJsonArray())
            put("activated_tools", activated.toJsonStringArray())
            put("already_active_tools", alreadyActive.toJsonStringArray())
            put("tools", buildToolsArray(activated, toolCatalog.associateBy { it.name }, strategy))
        }.toString()

    private fun buildToolsArray(
        activated: List<String>,
        catalogByName: Map<String, ToolCatalogEntry>,
        strategy: ToolCallStrategy,
    ): JsonArray =
        buildJsonArray {
            activated.forEach { name ->
                val entry = catalogByName.getValue(name)
                val def = ToolDefinition.fromName(name)
                add(
                    buildJsonObject {
                        put("name", entry.name)
                        put("description", entry.description)
                        put(
                            "parameters",
                            def?.schema?.toJsonObject() ?: emptyJsonObject(),
                        )
                        if (def != null) {
                            put("call_example", def.toExample(strategy))
                        }
                    },
                )
            }
        }

    private fun List<ToolSearchMatch>.toJsonArray(): JsonArray =
        buildJsonArray {
            forEach { match ->
                add(
                    buildJsonObject {
                        put("name", match.name)
                        put("description", match.description)
                        put("score", match.score)
                        put("match_method", match.matchMethod.name.lowercase())
                    },
                )
            }
        }

    private fun emptyQueryPayload(query: String): String =
        buildJsonObject {
            put("status", "error")
            put("message", ToolSearchThresholds.EMPTY_QUERY_ERROR_MESSAGE)
            put("query", query)
            put("matches", buildJsonArray {})
            put("activated_tools", buildJsonArray {})
            put("already_active_tools", buildJsonArray {})
            put("tools", buildJsonArray {})
        }.toString()

    private fun List<String>.toJsonStringArray(): JsonArray = buildJsonArray { forEach { add(JsonPrimitive(it)) } }

    private fun emptyJsonObject(): JsonElement = JsonObject(emptyMap())
}
