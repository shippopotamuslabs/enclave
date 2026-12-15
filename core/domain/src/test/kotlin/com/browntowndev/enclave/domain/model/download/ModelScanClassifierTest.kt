package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModelScanClassifierTest {
    @Test
    fun `classifyQnnZipOutcome handles present artifacts, incomplete zip, hash match, and hash mismatch`() {
        val completeZip = AssetScanOutcome(missing = false, invalid = false)
        assertFalse(
            ModelScanClassifier
                .classifyQnnZipOutcome(artifactsPresent = true, zipArtifactOutcome = completeZip) { error("unused") }
                .localZipReady,
        )

        val missingZip = AssetScanOutcome(missing = true, invalid = false)
        assertEquals(
            missingZip,
            ModelScanClassifier.classifyQnnZipOutcome(artifactsPresent = false, zipArtifactOutcome = missingZip) {
                error("unused")
            },
        )

        val matched =
            ModelScanClassifier.classifyQnnZipOutcome(artifactsPresent = false, zipArtifactOutcome = completeZip) {
                true
            }
        assertTrue(matched.localZipReady)
        assertFalse(matched.invalid)

        val mismatched =
            ModelScanClassifier.classifyQnnZipOutcome(artifactsPresent = false, zipArtifactOutcome = completeZip) {
                false
            }
        assertTrue(mismatched.invalid)
        assertFalse(mismatched.localZipReady)
    }

    @Test
    fun `aggregate and unresolvedAssets preserve precedence and deduplicate overlaps`() {
        val chat = ModelPackTestFixtures.diffusionAsset()
        val whisper = ModelPackTestFixtures.whisperAsset()
        val qnn = ModelPackTestFixtures.sdxlQnnPackUtilityAsset()
        val scanResult =
            ModelScanClassifier.aggregate(
                listOf(
                    chat to AssetScanOutcome(missing = true, invalid = false),
                    whisper to AssetScanOutcome(missing = false, invalid = true, partialBytes = mapOf("whisper.bin" to 10L)),
                    qnn to AssetScanOutcome(missing = false, invalid = false, localZipReady = true),
                    qnn to AssetScanOutcome(missing = false, invalid = false, localZipReady = true),
                ),
            )

        assertFalse(scanResult.allValid)
        assertEquals(listOf(chat), scanResult.missingModels)
        assertEquals(listOf(whisper), scanResult.invalidModels)
        assertEquals(listOf(qnn), scanResult.localZipInstallModels)

        val overlappingResult =
            scanResult.copy(missingModels = listOf(chat, qnn))
        val expectedAssets: List<LocalModelAsset> = listOf(chat, whisper, qnn)
        assertEquals(listOf(chat, qnn, whisper), overlappingResult.unresolvedAssets(expectedAssets))
    }
}
