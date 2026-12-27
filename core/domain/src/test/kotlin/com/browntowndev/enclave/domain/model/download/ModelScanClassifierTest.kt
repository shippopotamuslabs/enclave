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
                .classifyQnnZipOutcome(
                    artifactsPresent = true,
                    zipArtifactOutcome = completeZip,
                    zipArtifactLocalFileName = ModelPackTestFixtures.SDXL_QNN_PACK_FILE,
                ) { error("unused") }
                .localZipReady,
        )

        val missingZip = AssetScanOutcome(missing = true, invalid = false)
        assertEquals(
            missingZip,
            ModelScanClassifier.classifyQnnZipOutcome(
                artifactsPresent = false,
                zipArtifactOutcome = missingZip,
                zipArtifactLocalFileName = ModelPackTestFixtures.SDXL_QNN_PACK_FILE,
            ) {
                error("unused")
            },
        )

        val matched =
            ModelScanClassifier.classifyQnnZipOutcome(
                artifactsPresent = false,
                zipArtifactOutcome = completeZip,
                zipArtifactLocalFileName = ModelPackTestFixtures.SDXL_QNN_PACK_FILE,
            ) {
                true
            }
        assertTrue(matched.localZipReady)
        assertFalse(matched.invalid)

        val mismatched =
            ModelScanClassifier.classifyQnnZipOutcome(
                artifactsPresent = false,
                zipArtifactOutcome = completeZip,
                zipArtifactLocalFileName = ModelPackTestFixtures.SDXL_QNN_PACK_FILE,
            ) {
                false
            }
        assertTrue(mismatched.invalid)
        assertFalse(mismatched.localZipReady)
        assertEquals(
            listOf(ModelPackTestFixtures.SDXL_QNN_PACK_FILE),
            mismatched.missingOrInvalidArtifactFileNames,
        )

        val qnn = ModelPackTestFixtures.sdxlQnnPackUtilityAsset()
        val scanResult = ModelScanClassifier.aggregate(listOf(qnn to mismatched))
        assertEquals(listOf(qnn), scanResult.invalidModels)
        assertEquals(
            listOf(ModelPackTestFixtures.SDXL_QNN_PACK_FILE),
            scanResult.missingOrInvalidFileNames,
        )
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
        assertEquals(emptyList<String>(), scanResult.missingOrInvalidFileNames)

        val overlappingResult =
            scanResult.copy(missingModels = listOf(chat, qnn))
        val expectedAssets: List<LocalModelAsset> = listOf(chat, whisper, qnn)
        assertEquals(listOf(chat, qnn, whisper), overlappingResult.unresolvedAssets(expectedAssets))
    }

    @Test
    fun `aggregate unions per-artifact missing or invalid names distinct`() {
        val chat = ModelPackTestFixtures.diffusionAsset()
        val whisper = ModelPackTestFixtures.whisperAsset()
        val scanResult =
            ModelScanClassifier.aggregate(
                listOf(
                    chat to
                        AssetScanOutcome(
                            missing = true,
                            invalid = false,
                            missingOrInvalidArtifactFileNames = listOf("mmproj.gguf"),
                        ),
                    whisper to
                        AssetScanOutcome(
                            missing = false,
                            invalid = true,
                            missingOrInvalidArtifactFileNames = listOf("whisper.bin", "mmproj.gguf"),
                        ),
                ),
            )

        assertEquals(listOf("mmproj.gguf", "whisper.bin"), scanResult.missingOrInvalidFileNames)
    }

    @Test
    fun `isValidPartialDownload checks expected size, sha, and resume offset bounds`() {
        val artifact =
            com.browntowndev.enclave.domain.model.config.LocalModelArtifact(
                remoteFileName = "model.gguf",
                localFileName = "model.gguf",
                sha256 = "expected-sha",
                sizeInBytes = 100L,
            )
        assertTrue(ModelScanClassifier.isValidPartialDownload(100L, "expected-sha", artifact, 1L))
        assertTrue(ModelScanClassifier.isValidPartialDownload(100L, "expected-sha", artifact, 99L))
        assertFalse(ModelScanClassifier.isValidPartialDownload(99L, "expected-sha", artifact, 50L))
        assertFalse(ModelScanClassifier.isValidPartialDownload(100L, "wrong-sha", artifact, 50L))
        assertFalse(ModelScanClassifier.isValidPartialDownload(100L, "expected-sha", artifact, 0L))
        assertFalse(ModelScanClassifier.isValidPartialDownload(100L, "expected-sha", artifact, 100L))
    }
}
