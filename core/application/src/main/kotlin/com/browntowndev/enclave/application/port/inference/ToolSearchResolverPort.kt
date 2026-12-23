package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.inference.ToolSearchResult

/**
 * Port for hybrid (BM25 + embedding) tool-discovery search producing the
 * `tool_discovery_tool` result payload.
 *
 * [EmbeddingEnginePort] is passed per call because the caller
 * (`SearchToolsHostCoordinator`) owns the exact engine instance also used to
 * build the search index; implementations must use that instance for the
 * embedding fallback rather than a separately bound one.
 */
interface ToolSearchResolverPort {
    // ENC-943 (LongParameterList, 7 params): Contract surface: parameters are the port/DAO call contract.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    suspend fun resolve(
        query: String,
        limit: Int,
        toolCatalog: List<ToolCatalogEntry>,
        activeTools: List<ToolDefinition>,
        searchIndex: ToolSearchIndexSnapshot,
        embeddingEngine: EmbeddingEnginePort,
        strategy: ToolCallStrategy,
    ): ToolSearchResult
}
