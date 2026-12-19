package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.core.infrastructure.toolsearch.ToolSearchResolverCore
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.inference.ToolSearchResult

/**
 * [ToolSearchResolverPort] fake (ENC-694). Delegates to the production
 * [ToolSearchResolverCore] (`:core:infrastructure:toolsearch`), the class
 * bound directly as the production port, so host-loop integration tests in modules
 * that cannot depend on :core:infrastructure:data exercise real BM25/
 * embedding ranking and the byte-identical wire format (ENC-792; the fake
 * previously ran a simplified exact-name-only copy that had diverged from
 * production in ranking, scores, limit handling, embedding fallback, and
 * LiteRT strategy filtering). Production behavior is pinned by
 * `ToolSearchResolverCoreTest` and `FakeToolSearchResolverPortParityTest`
 * in :core:infrastructure:data. Seed [resultOverride] to script an exact
 * result, or [failure] to throw. Records every queried capability text.
 */
class FakeToolSearchResolverPort(
    private val delegate: ToolSearchResolverCore = ToolSearchResolverCore(),
) : ToolSearchResolverPort {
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
        queries += query.trim()
        failure?.let { throw it }
        resultOverride?.let { return it }
        return delegate.resolve(
            query = query,
            limit = limit,
            toolCatalog = toolCatalog,
            activeTools = activeTools,
            searchIndex = searchIndex,
            embeddingEngine = embeddingEngine,
            strategy = strategy,
        )
    }
}
