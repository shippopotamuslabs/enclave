package com.browntowndev.enclave.core.infrastructure.inference.titlegen

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.core.infrastructure.inference.FakeUtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.FakeUtilityModelAssets
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxLoadCoordinator
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertNull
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
    fun returnsNullAndDegradesSilentlyOnFileReadingExceptions() =
        runTest {
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_ENCODER] = "non_existent_file.onnx"
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_DECODER] = "non_existent_data"
            utilityModelFilePort.utilityPaths[UtilityType.TITLE_GENERATOR_TOKENIZER] = "non_existent_tokenizer.json"

            val result = titleGenerator.generateTitle("Generate title please")
            assertNull(result)
        }
}
