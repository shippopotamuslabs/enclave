package com.browntowndev.enclave.feature.inference.moderation

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.port.inference.ImageModerationResult
import com.browntowndev.enclave.feature.inference.FakeUtilityModelFilePort
import com.browntowndev.enclave.feature.inference.utilityonnx.FakeUtilityModelAssets
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class OnnxImageSafetyClassifierTest {
    private lateinit var classifier: OnnxImageSafetyClassifier

    @BeforeEach
    fun setup() {
        // No path seeded: the fake resolves null, so the classifier degrades silently.
        val utilityModelFilePort = FakeUtilityModelFilePort()
        classifier =
            OnnxImageSafetyClassifier(
                assets =
                    FakeUtilityModelAssets(
                        "models/image_safety_classifier/model_config.json" to
                            """{"model_path":"model.onnx","labels":["safe","unsafe"]}""",
                    ),
                utilityModelFilePort = utilityModelFilePort,
                loggingPort = FakeLoggingPort(),
            )
    }

    @Test
    fun classify_malformedBytes_degradesSilentlyToNotBlocked() =
        runTest {
            val result = classifier.classify(byteArrayOf(0x00, 0x01, 0x02))

            assertNotBlocked(result)
        }

    @Test
    fun classify_emptyBytes_neverThrowsAndDegrades() =
        runTest {
            val result = classifier.classify(ByteArray(0))

            assertNotBlocked(result)
        }

    @Test
    fun classify_calledRepeatedly_doesNotThrowAcrossInvocations() =
        runTest {
            repeat(3) {
                val result = classifier.classify(byteArrayOf(0x00))
                assertNotBlocked(result)
            }
        }

    private fun assertNotBlocked(result: ImageModerationResult) {
        assertNotNull(result)
        assertFalse(result.blocked, "Silent-degrade path must never report a block.")
    }
}
