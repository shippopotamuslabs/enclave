package com.browntowndev.enclave.feature.inference.moderation

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.feature.inference.FakeUtilityModelFilePort
import com.browntowndev.enclave.feature.inference.utilityonnx.FakeUtilityModelAssets
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ResponseModerationClassifierTest {
    private lateinit var utilityModelFilePort: UtilityModelFilePort
    private lateinit var classifier: ResponseModerationClassifier

    @BeforeEach
    fun setup() {
        // No path seeded: the fake resolves null, so the classifier degrades silently.
        utilityModelFilePort = FakeUtilityModelFilePort()
        classifier =
            ResponseModerationClassifier(
                assets =
                    FakeUtilityModelAssets(
                        "models/nsfw_text_classifier/model_config.json" to
                            """{"model_path":"model.onnx","tokenizer_path":"tokenizer.json","labels":["safe","unsafe"]}""",
                    ),
                utilityModelFilePort = utilityModelFilePort,
                loggingPort = FakeLoggingPort(),
            )
    }

    @Test
    fun classify_modelNotDownloaded_returnsEmptyScores() =
        runTest {
            val result = classifier.classify("some text that should be moderated")

            assertNotNull(result)
            assertTrue(result.scoresByLabel.isEmpty(), "Empty scores expected when model is unavailable.")
            assertTrue(result.thresholds.isEmpty())
        }

    @Test
    fun classify_emptyPrompt_returnsEmptyScores() =
        runTest {
            val result = classifier.classify("")

            assertNotNull(result)
            assertTrue(result.scoresByLabel.isEmpty())
        }

    @Test
    fun classify_calledRepeatedly_doesNotThrowAcrossInvocations() =
        runTest {
            repeat(3) {
                val result = classifier.classify("repeat test")
                assertTrue(result.scoresByLabel.isEmpty())
            }
        }
}
