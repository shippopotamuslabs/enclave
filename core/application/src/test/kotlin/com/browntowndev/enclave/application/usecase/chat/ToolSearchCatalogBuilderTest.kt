package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolSearchCatalogBuilderTest {
    @Test
    fun `TSD-16 catalog builder embeds every catalog entry once`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            embeddingEngine.uniformEmbedding = ToolSearchTestFixtures.genericTestEmbedding()

            val snapshot =
                ToolSearchCatalogBuilder.build(
                    catalog = ToolSearchTestFixtures.bm25Catalog,
                    embeddingEngine = embeddingEngine,
                )

            assertEquals(3, snapshot.embeddingsByToolName.size)
            assertEquals(
                ToolSearchThresholds.EMBEDDING_DIMENSION,
                snapshot.embeddingsByToolName.getValue("append_sections").size,
            )
            assertEquals(3, embeddingEngine.queries.size)
        }

    @Test
    fun `catalog builder degrades to BM25-only when embedding model is not ready (ENC-1474)`() =
        runTest {
            val embeddingEngine =
                FakeEmbeddingEngine().apply {
                    failure = EmbeddingModelNotReadyException("Utility ONNX unsupported on this ABI [x86_64]")
                }

            val snapshot =
                ToolSearchCatalogBuilder.build(
                    catalog = ToolSearchTestFixtures.bm25Catalog,
                    embeddingEngine = embeddingEngine,
                )

            assertTrue(snapshot.embeddingsByToolName.isEmpty())
        }
}
