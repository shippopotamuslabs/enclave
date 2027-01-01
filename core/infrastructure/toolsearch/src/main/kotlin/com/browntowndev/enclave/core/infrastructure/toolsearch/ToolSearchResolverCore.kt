package com.browntowndev.enclave.core.infrastructure.toolsearch

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
import com.browntowndev.enclave.domain.model.inference.LiteRtNativeToolNames
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolMatchMethod
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.inference.ToolSearchMatch
import com.browntowndev.enclave.domain.model.inference.ToolSearchResult
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import com.browntowndev.enclave.domain.search.ToolCosineSimilarity
import javax.inject.Inject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The single production implementation of [ToolSearchResolverPort]
 * (ENC-694, extracted ENC-792): BM25 search, embedding fallback, LiteRT
 * strategy filtering, activation bookkeeping, and the
 * `tool_discovery_tool` result JSON rendering (status/query/matches/
 * activated/already-active/tools and the empty-query error payload).
 *
 * It lives in `:core:infrastructure:toolsearch`, a leaf infrastructure
 * module, and is bound directly to [ToolSearchResolverPort] by
 * `DataToolingRepositoryModule` in `:core:infrastructure:data` (no
 * pass-through adapter). The test fake (`FakeToolSearchResolverPort` in
 * `:core:support:testing`) delegates to this same class, typed as the
 * concrete core, so the fake cannot drift from production or have its
 * delegate substituted away. Rendering stays byte-identical to the former
 * data-layer implementation; `ToolSearchResolverCoreTest` in
 * `:core:infrastructure:data` pins the exact payload strings.
 */
class ToolSearchResolverCore
    @Inject
    constructor() : ToolSearchResolverPort {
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
        if (trimmedQuery.isEmpty()) {
            return ToolSearchResult(
                resultJson = emptyQueryPayload(trimmedQuery),
                activatedToolNames = emptyList(),
            )
        }

        val effectiveLimit = limit.coerceIn(1, ToolSearchThresholds.MAX_SEARCH_LIMIT)
        val descriptionsByName = toolCatalog.associate { it.name to it.description }
        val activeNames = activeTools.map { it.name }.toSet()
        val catalogByName = toolCatalog.associateBy { it.name }

        val inputs =
            MatchCollectionInputs(
                trimmedQuery = trimmedQuery,
                effectiveLimit = effectiveLimit,
                descriptionsByName = descriptionsByName,
                searchIndex = searchIndex,
                embeddingEngine = embeddingEngine,
                strategy = strategy,
            )
        val matches = collectMatches(inputs)
        val partition = partitionActivated(matches, activeNames, catalogByName)
        // ENC-1318: expand atomic families and transitive prerequisites BEFORE
        // rendering the payload so surfaced tools (activated_tools + tools[])
        // and callable tools (activatedToolNames) are identical by construction.
        val expandedActivated =
            ToolDefinition
                .expandFamiliesAndPrerequisites(partition.first)
                .filter { name -> name in catalogByName && name !in activeNames }
        val expandedPartition = expandedActivated to partition.second

        return ToolSearchResult(
            resultJson = successPayload(trimmedQuery, matches, expandedPartition, catalogByName, strategy),
            activatedToolNames = expandedActivated,
        )
    }

    private data class MatchCollectionInputs(
        val trimmedQuery: String,
        val effectiveLimit: Int,
        val descriptionsByName: Map<String, String>,
        val searchIndex: ToolSearchIndexSnapshot,
        val embeddingEngine: EmbeddingEnginePort,
        val strategy: ToolCallStrategy,
    )

    private suspend fun collectMatches(inputs: MatchCollectionInputs): List<ToolSearchMatch> {
        var matches =
            inputs.searchIndex.bm25
                .search(
                    query = inputs.trimmedQuery,
                    limit = inputs.searchIndex.documents.size.coerceAtLeast(inputs.effectiveLimit),
                    descriptionsByName = inputs.descriptionsByName,
                ).filter { match -> match.score > 0.0 }
                .take(inputs.effectiveLimit)
        matches = filterMatchesForStrategy(matches, inputs.strategy)
        val topBm25Score = matches.firstOrNull()?.score ?: 0.0
        // ENC-1474: a BM25-only index (degraded catalog build) has no
        // embeddings to fall back to, and a not-ready embedding engine must
        // not escape either path — weak queries keep their BM25 matches.
        if ((matches.isEmpty() || topBm25Score < ToolSearchThresholds.TAU_BM25) &&
            inputs.searchIndex.embeddingsByToolName.isNotEmpty()
        ) {
            val queryEmbedding =
                try {
                    inputs.embeddingEngine.getEmbedding(inputs.trimmedQuery)
                } catch (_: EmbeddingModelNotReadyException) {
                    null
                }
            if (queryEmbedding != null) {
                matches =
                    embeddingSearch(
                        queryEmbedding = queryEmbedding,
                        searchIndex = inputs.searchIndex,
                        descriptionsByName = inputs.descriptionsByName,
                        limit = inputs.effectiveLimit,
                    )
                matches = filterMatchesForStrategy(matches, inputs.strategy)
            }
        }
        return matches
    }

    private fun partitionActivated(
        matches: List<ToolSearchMatch>,
        activeNames: Set<String>,
        catalogByName: Map<String, ToolCatalogEntry>,
    ): Pair<List<String>, List<String>> {
        val activated = mutableListOf<String>()
        val alreadyActive = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        matches.forEach { match ->
            if (!seen.add(match.name)) return@forEach
            if (match.name in activeNames) {
                alreadyActive += match.name
            } else if (catalogByName.containsKey(match.name)) {
                activated += match.name
            }
        }
        return activated to alreadyActive
    }

    private fun successPayload(
        trimmedQuery: String,
        matches: List<ToolSearchMatch>,
        partition: Pair<List<String>, List<String>>,
        catalogByName: Map<String, ToolCatalogEntry>,
        strategy: ToolCallStrategy,
    ): String =
        buildJsonObject {
            put("status", "ok")
            put("query", trimmedQuery)
            put("matches", matches.toJsonArray())
            put("activated_tools", partition.first.toJsonStringArray())
            put("already_active_tools", partition.second.toJsonStringArray())
            put(
                "tools",
                buildToolsArray(
                    activated = partition.first,
                    catalogByName = catalogByName,
                    strategy = strategy,
                ),
            )
        }.toString()

    private fun filterMatchesForStrategy(
        matches: List<ToolSearchMatch>,
        strategy: ToolCallStrategy,
    ): List<ToolSearchMatch> =
        if (strategy == ToolCallStrategy.LITE_RT_NATIVE) {
            matches.filter { match -> LiteRtNativeToolNames.isCallable(match.name) }
        } else {
            matches
        }

    private suspend fun embeddingSearch(
        queryEmbedding: FloatArray,
        searchIndex: ToolSearchIndexSnapshot,
        descriptionsByName: Map<String, String>,
        limit: Int,
    ): List<ToolSearchMatch> {
        val normalizedQuery = ToolCosineSimilarity.l2Normalize(queryEmbedding)
        return searchIndex.embeddingsByToolName
            .map { (toolName, embedding) ->
                val score = ToolCosineSimilarity.cosine(normalizedQuery, embedding)
                ToolSearchMatch(
                    name = toolName,
                    description = descriptionsByName[toolName].orEmpty(),
                    score = score,
                    matchMethod = ToolMatchMethod.EMBEDDING,
                )
            }.filter { match -> match.score >= ToolSearchThresholds.TAU_EMBED }
            .sortedByDescending { it.score }
            .take(limit)
    }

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
                            def?.schema?.toJsonObject() ?: JsonObject(emptyMap()),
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
}
