package com.browntowndev.enclave.core.infrastructure.inference.titlegen

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.core.infrastructure.inference.FakeUtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.FakeUtilityModelAssets
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityModelAssets
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxLoadCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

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
                loggingPort = FakeLoggingPort(),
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
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = "path/to/data"
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = "path/to/tokenizer"

            val result = titleGenerator.generateTitle("Generate title please")
            assertNull(result)
        }

    @Test
    fun returnsNullAndDegradesSilentlyWhenDataPathIsUnresolved() =
        runTest {
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = "path/to/model.onnx"
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = null
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = "path/to/tokenizer"

            val result = titleGenerator.generateTitle("Generate title please")
            assertNull(result)
        }

    @Test
    fun returnsNullAndDegradesSilentlyWhenTokenizerPathIsUnresolved() =
        runTest {
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = "path/to/model.onnx"
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = "path/to/data"
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = null

            val result = titleGenerator.generateTitle("Generate title please")
            assertNull(result)
        }

    @Test
    fun returnsNullAndLogsWarningOnLinkageFailure() =
        runTest {
            val loggingPort = FakeLoggingPort()
            val generator =
                OnnxChatTitleGenerator(
                    assets =
                        UtilityModelAssets {
                            throw UnsatisfiedLinkError("libonnxruntime4j_jni.so missing")
                        },
                    utilityModelFilePort =
                        FakeUtilityModelFilePort().apply {
                            utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = "path/to/model.onnx"
                            utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = "path/to/data"
                            utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = "path/to/tokenizer"
                        },
                    loadCoordinator = UtilityOnnxLoadCoordinator(),
                    loggingPort = loggingPort,
                )

            val result = generator.generateTitle("Generate title please")

            assertNull(result)
            assertTrue(
                loggingPort.warningWithThrowableCalls.any { it.throwable is UnsatisfiedLinkError },
                "expected a warning recorded for the linkage failure",
            )
        }

    @Test
    fun propagatesCancellationInsteadOfDegradingSilently() =
        runTest {
            val generator =
                OnnxChatTitleGenerator(
                    assets =
                        UtilityModelAssets {
                            throw CancellationException("cancelled")
                        },
                    utilityModelFilePort =
                        FakeUtilityModelFilePort().apply {
                            utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = "path/to/model.onnx"
                            utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = "path/to/data"
                            utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = "path/to/tokenizer"
                        },
                    loadCoordinator = UtilityOnnxLoadCoordinator(),
                    loggingPort = FakeLoggingPort(),
                )

            var thrown: Throwable? = null
            try {
                generator.generateTitle("Generate title please")
            } catch (e: CancellationException) {
                thrown = e
            }
            assertTrue(thrown is CancellationException, "expected CancellationException to propagate")
        }

    @Test
    fun returnsNullAndDegradesSilentlyOnFileReadingExceptions() =
        runTest {
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = "non_existent_file.onnx"
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = "non_existent_data"
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = "non_existent_tokenizer.json"

            val result = titleGenerator.generateTitle("Generate title please")
            assertNull(result)
        }
}
