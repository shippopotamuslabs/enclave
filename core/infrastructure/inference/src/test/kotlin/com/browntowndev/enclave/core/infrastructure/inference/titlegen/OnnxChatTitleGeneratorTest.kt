package com.browntowndev.enclave.core.infrastructure.inference.titlegen

import com.browntowndev.enclave.core.infrastructure.inference.FakeUtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.FakeUtilityModelAssets
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.InProcessUtilityOnnxBackend
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityModelAssets
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxExecutionBackend
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxGenerationRequest
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxLoadCoordinator
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.computeUtilityOnnxTimeoutMs
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

class OnnxChatTitleGeneratorTest {
    private lateinit var utilityModelFilePort: FakeUtilityModelFilePort
    private lateinit var titleGenerator: OnnxChatTitleGenerator

    @BeforeEach
    fun setup() {
        utilityModelFilePort = FakeUtilityModelFilePort()
        titleGenerator =
            OnnxChatTitleGenerator(
                assets =
                    FakeUtilityModelAssets(
                        "models/chat_title_generator/model_config.json" to
                            """{"instruction":"Generate a title: "}""",
                    ),
                utilityModelFilePort = utilityModelFilePort,
                loadCoordinator = UtilityOnnxLoadCoordinator(),
                backend = InProcessUtilityOnnxBackend("OnnxChatTitleGen"),
            )
    }

    @Test
    fun returnsNullOnEmptyPromptWithoutResolvingPaths() =
        runTest {
            val result = titleGenerator.generateTitle("   ")
            assertNull(result)
        }

    @Test
    fun returnsNullAndDegradesSilentlyWhenGraphPathIsUnresolved() =
        runTest {
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = null
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = DownloadedModelPath("/path/to/data")
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = DownloadedModelPath("/path/to/tokenizer")

            val result = titleGenerator.generateTitle("Generate title please")
            assertNull(result)
        }

    @Test
    fun returnsNullAndDegradesSilentlyWhenDataPathIsUnresolved() =
        runTest {
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = DownloadedModelPath("/path/to/model.onnx")
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = null
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = DownloadedModelPath("/path/to/tokenizer")

            val result = titleGenerator.generateTitle("Generate title please")
            assertNull(result)
        }

    @Test
    fun returnsNullAndDegradesSilentlyWhenTokenizerPathIsUnresolved() =
        runTest {
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = DownloadedModelPath("/path/to/model.onnx")
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = DownloadedModelPath("/path/to/data")
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = null

            val result = titleGenerator.generateTitle("Generate title please")
            assertNull(result)
        }

    @Test
    fun returnsNullAndLogsWarningOnLinkageFailure() =
        runTest {
            withRecordingDebugLog { logging ->
                val generator =
                    generatorWith(
                        assets =
                            UtilityModelAssets {
                                throw UnsatisfiedLinkError("libonnxruntime4j_jni.so missing")
                            },
                    )

                val result = generator.generateTitle("Generate title please")

                assertNull(result)
                // DebugLog sanitizes throwables into a copy whose message carries
                // the original class name, so assert on the message, not the type.
                assertTrue(
                    logging.warningWithThrowableCalls.any {
                        it.tag == "OnnxChatTitleGen" &&
                            it.throwable.message?.contains("UnsatisfiedLinkError") == true
                    },
                    "expected a warning recorded for the linkage failure",
                )
            }
        }

    @Test
    fun propagatesCancellationInsteadOfDegradingSilently() =
        runTest {
            val generator =
                generatorWith(
                    assets =
                        UtilityModelAssets {
                            throw CancellationException("cancelled")
                        },
                )

            assertFailsWith<CancellationException> {
                generator.generateTitle("Generate title please")
            }
        }

    @Test
    fun returnsNullAndDegradesSilentlyOnFileReadingExceptions() =
        runTest {
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = DownloadedModelPath("/non_existent_file.onnx")
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = DownloadedModelPath("/non_existent_data")
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = DownloadedModelPath("/non_existent_tokenizer.json")

            val result = titleGenerator.generateTitle("Generate title please")
            assertNull(result)
        }

    @Test
    fun truncatesPromptToMaxInputCharsAndTrimsBackendOutput() =
        runTest {
            var capturedRequest: UtilityOnnxGenerationRequest? = null
            val generator =
                generatorWith(
                    assets =
                        FakeUtilityModelAssets(
                            "models/chat_title_generator/model_config.json" to
                                """{"instruction":"Title: ","max_input_chars":5,"max_output_tokens":24}""",
                        ),
                    backend =
                        UtilityOnnxExecutionBackend { request ->
                            capturedRequest = request
                            "  Sourdough Bread  "
                        },
                )

            val result = generator.generateTitle("1234567890")

            assertEquals("12345", capturedRequest?.userMessage)
            assertEquals("Sourdough Bread", result)
            assertTrue((capturedRequest?.timeoutMs ?: 0L) >= 30_000L)
        }

    @Test
    fun compactionConfigReceivesLargerTimeoutBudgetThanTitleGeneration() {
        val titleTimeout =
            computeUtilityOnnxTimeoutMs(
                TitleGenAssetConfig.parse("""{"max_input_chars":1500,"max_output_tokens":24}"""),
            )
        val compactionTimeout =
            computeUtilityOnnxTimeoutMs(
                TitleGenAssetConfig.parse("""{"max_input_chars":28000,"max_output_tokens":768}"""),
            )

        assertTrue(
            compactionTimeout > titleTimeout && compactionTimeout >= 180_000L,
            "Expected compaction timeout ($compactionTimeout) >> title timeout ($titleTimeout)",
        )
    }

    private fun generatorWith(
        assets: UtilityModelAssets,
        backend: UtilityOnnxExecutionBackend = InProcessUtilityOnnxBackend("OnnxChatTitleGen"),
    ): OnnxChatTitleGenerator =
        OnnxChatTitleGenerator(
            assets = assets,
            utilityModelFilePort =
                FakeUtilityModelFilePort().apply {
                    utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = DownloadedModelPath("/path/to/model.onnx")
                    utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = DownloadedModelPath("/path/to/data")
                    utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = DownloadedModelPath("/path/to/tokenizer")
                },
            loadCoordinator = UtilityOnnxLoadCoordinator(),
            backend = backend,
        )
}
