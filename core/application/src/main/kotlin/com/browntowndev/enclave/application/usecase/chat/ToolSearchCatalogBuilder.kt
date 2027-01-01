package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.NoopToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.emitFailureOutcomeSafely
import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.search.ToolBm25Index
import com.browntowndev.enclave.domain.search.toSearchDocument
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock

/** Bounded operation name for degraded tool-search catalog builds (ENC-1474). */
internal const val TOOL_SEARCH_CATALOG_OPERATION: String = "tool_search.catalog.build"

object ToolSearchCatalogBuilder {
    /** BM25-only snapshot; embedding fallback is a no-op until [build] precomputes vectors. */
    fun buildBm25Only(catalog: List<ToolCatalogEntry>): ToolSearchIndexSnapshot {
        val documents = catalog.map { entry -> entry.toSearchDocument() }
        return ToolSearchIndexSnapshot(
            documents = documents,
            bm25 = ToolBm25Index.build(documents),
            embeddingsByToolName = emptyMap(),
        )
    }

    suspend fun build(
        catalog: List<ToolCatalogEntry>,
        embeddingEngine: EmbeddingEnginePort,
        embeddingCache: ToolSearchEmbeddingCachePort = NoopToolSearchEmbeddingCachePort,
        telemetry: Telemetry = NoopTelemetry,
        clock: Clock = SystemClock(),
    ): ToolSearchIndexSnapshot =
        try {
            buildWithEmbeddings(catalog, embeddingEngine, embeddingCache)
        } catch (_: EmbeddingModelNotReadyException) {
            // Missing model or unsupported ABI (ENC-1474): record one bounded
            // expected-failure outcome per build, then BM25-only stays usable.
            telemetry.emitFailureOutcomeSafely(
                operationName = TOOL_SEARCH_CATALOG_OPERATION,
                errorType = OperationErrorType.MODEL_NOT_READY,
                isTerminal = false,
                timestampMs = clock.currentTimeMillis(),
                onFailure = {},
            )
            buildBm25Only(catalog)
        }

    private suspend fun buildWithEmbeddings(
        catalog: List<ToolCatalogEntry>,
        embeddingEngine: EmbeddingEnginePort,
        embeddingCache: ToolSearchEmbeddingCachePort,
    ): ToolSearchIndexSnapshot {
        embeddingCache.ensureStaticToolsWarmed(embeddingEngine)
        val documents = catalog.map { entry -> entry.toSearchDocument() }
        val embeddingsByToolName =
            buildMap {
                documents.forEach { document ->
                    val embedding =
                        embeddingCache.normalizedEmbeddingFor(
                            toolName = document.toolName,
                            searchableText = document.searchableText,
                            embeddingEngine = embeddingEngine,
                        )
                    put(document.toolName, embedding.copyOf())
                }
            }
        return ToolSearchIndexSnapshot(
            documents = documents,
            bm25 = ToolBm25Index.build(documents),
            embeddingsByToolName = embeddingsByToolName,
        )
    }
}
