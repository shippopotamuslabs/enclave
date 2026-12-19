package com.browntowndev.enclave.core.infrastructure.data.toolsearch

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.core.toolsearch.ToolSearchResolverCore
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.inference.ToolSearchResult
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Production [ToolSearchResolverPort] adapter for
 * :core:infrastructure:data (ENC-694). All search and payload logic lives
 * in [ToolSearchResolverCore] (`:core:support:toolsearch`), shared with
 * `FakeToolSearchResolverPort` so the fake cannot drift from production
 * (ENC-792); this class only provides the Hilt binding shape.
 * `ToolSearchResolverImplTest` pins the exact payload strings.
 */
@Singleton
class ToolSearchResolverImpl
    @Inject
    constructor() : ToolSearchResolverPort {
        private val core = ToolSearchResolverCore()

        override suspend fun resolve(
            query: String,
            limit: Int,
            toolCatalog: List<ToolCatalogEntry>,
            activeTools: List<ToolDefinition>,
            searchIndex: ToolSearchIndexSnapshot,
            embeddingEngine: EmbeddingEnginePort,
            strategy: ToolCallStrategy,
        ): ToolSearchResult =
            core.resolve(
                query = query,
                limit = limit,
                toolCatalog = toolCatalog,
                activeTools = activeTools,
                searchIndex = searchIndex,
                embeddingEngine = embeddingEngine,
                strategy = strategy,
            )
    }
