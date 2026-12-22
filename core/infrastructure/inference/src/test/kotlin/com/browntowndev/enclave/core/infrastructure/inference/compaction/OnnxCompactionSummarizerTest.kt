package com.browntowndev.enclave.core.infrastructure.inference.compaction

import com.browntowndev.enclave.core.infrastructure.inference.FakeUtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.FakeUtilityModelAssets
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.InProcessUtilityOnnxBackend
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxLoadCoordinator
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class OnnxCompactionSummarizerTest {
    private lateinit var utilityModelFilePort: FakeUtilityModelFilePort
    private lateinit var summarizer: OnnxCompactionSummarizer

    @BeforeEach
    fun setUp() {
        utilityModelFilePort = FakeUtilityModelFilePort()
        val loggingPort = FakeLoggingPort()
        summarizer =
            OnnxCompactionSummarizer(
                assets =
                    FakeUtilityModelAssets(
                        "models/compaction_summarizer/model_config.json" to
                            """{"instruction":"Summarize this history: "}""",
                    ),
                utilityModelFilePort = utilityModelFilePort,
                loadCoordinator = UtilityOnnxLoadCoordinator(),
                backend = InProcessUtilityOnnxBackend(loggingPort, "OnnxCompactionSum"),
                loggingPort = loggingPort,
            )
    }

    @Test
    fun isModelInstalled_falseWhenEncoderMissing() =
        runTest {
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = null
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = DownloadedModelPath("/decoder")
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = DownloadedModelPath("/tokenizer")

            assertNull(summarizer.summarize("hello"))
        }

    @Test
    fun summarize_returnsNullWhenModelPathsMissing() =
        runTest {
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = null
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = null
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = null

            assertNull(summarizer.summarize("Summarize this history"))
        }

    @Test
    fun summarize_returnsNullForBlankPrompt() =
        runTest {
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = DownloadedModelPath("/path")
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = DownloadedModelPath("/path")
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = DownloadedModelPath("/path")

            assertNull(summarizer.summarize("   "))
        }
}
