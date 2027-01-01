package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolSearchCatalogBuilderTest {
    @Test
    fun `TSD-16 catalog builder embeds every catalog entry once`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            embeddingEngine.uniformEmbedding = ToolSearchTestFixtures.genericTestEmbedding()
            val telemetry = FakeTelemetry()

            val snapshot =
                ToolSearchCatalogBuilder.build(
                    catalog = ToolSearchTestFixtures.bm25Catalog,
                    embeddingEngine = embeddingEngine,
                    telemetry = telemetry,
                    clock = TestClock(42L),
                )

            assertEquals(3, snapshot.embeddingsByToolName.size)
            assertEquals(
                ToolSearchThresholds.EMBEDDING_DIMENSION,
                snapshot.embeddingsByToolName.getValue("append_sections").size,
            )
            assertEquals(3, embeddingEngine.queries.size)
            assertTrue(telemetry.emittedOperationOutcomes.isEmpty())
        }

    @Test
    fun `catalog builder degrades to BM25-only when embedding model is not ready (ENC-1474)`() =
        runTest {
            val embeddingEngine =
                FakeEmbeddingEngine().apply {
                    failure = EmbeddingModelNotReadyException("Utility ONNX unsupported on this ABI [x86_64]")
                }
            val telemetry = FakeTelemetry()

            val snapshot =
                ToolSearchCatalogBuilder.build(
                    catalog = ToolSearchTestFixtures.bm25Catalog,
                    embeddingEngine = embeddingEngine,
                    telemetry = telemetry,
                    clock = TestClock(42L),
                )

            assertTrue(snapshot.embeddingsByToolName.isEmpty())
            assertEquals(1, telemetry.emittedOperationOutcomes.size)
            val outcome = telemetry.emittedOperationOutcomes.single()
            assertEquals(OperationName(TOOL_SEARCH_CATALOG_OPERATION), outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(OperationErrorType.MODEL_NOT_READY, outcome.errorType)
            assertEquals(42L, outcome.timestampMs)
            assertNull(outcome.exceptionClass)
            assertNull(outcome.exceptionMessage)
        }
}
