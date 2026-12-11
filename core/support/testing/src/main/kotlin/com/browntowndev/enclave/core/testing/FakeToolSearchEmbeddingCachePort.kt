package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort

/** In-memory [ToolSearchEmbeddingCachePort] fake (ENC-266); delegates computation to the supplied engine. */
class FakeToolSearchEmbeddingCachePort : ToolSearchEmbeddingCachePort {
    val cache = mutableMapOf<String, FloatArray>()
    var ensureStaticToolsWarmedCallCount: Int = 0
        private set

    override suspend fun ensureStaticToolsWarmed(embeddingEngine: EmbeddingEnginePort) {
        ensureStaticToolsWarmedCallCount++
    }

    override suspend fun normalizedEmbeddingFor(
        toolName: String,
        searchableText: String,
        embeddingEngine: EmbeddingEnginePort,
    ): FloatArray = cache.getOrPut(toolName) { embeddingEngine.getEmbedding(searchableText) }
}
