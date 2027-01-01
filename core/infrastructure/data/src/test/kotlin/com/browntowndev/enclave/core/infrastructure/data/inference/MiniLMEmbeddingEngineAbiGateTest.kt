package com.browntowndev.enclave.core.infrastructure.data.inference

import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertFailsWith

/** Single-use recording fake: the ABI gate must fail before any port call. */
private class RecordingUtilityModelFilePort : UtilityModelFilePort {
    var resolveUtilityModelPathCalls = 0
        private set

    override suspend fun resolveUtilityModelPath(utilityType: UtilityType): DownloadedModelPath? {
        resolveUtilityModelPathCalls++
        return null
    }

    override suspend fun resolveLocalModelPath(metadata: LocalModelMetadata): DownloadedModelPath? = null
}

@ExtendWith(RobolectricExtension::class)
class MiniLMEmbeddingEngineAbiGateTest {
    @Test
    fun `getEmbedding throws EmbeddingModelNotReadyException on x86_64-only ABI without touching the port`() =
        runTest {
            val port = RecordingUtilityModelFilePort()
            val engine =
                MiniLMEmbeddingEngine(
                    utilityModelFilePort = port,
                    supportedAbisProvider = { listOf("x86_64") },
                )

            assertFailsWith<EmbeddingModelNotReadyException> {
                engine.getEmbedding("hello")
            }
            assertEquals(0, port.resolveUtilityModelPathCalls)
        }
}
