package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocalImagePackDownloadPolicyTest {
    @Test
    fun `applyStartupDownloadPolicy skips slot suppression on directoryError while retaining essentials`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val juggernaut = ModelPackTestFixtures.juggernautDiffusionAsset()
        val result =
            DownloadModelsResult(
                allModels = emptyMap(),
                utilityAssets = listOf(whisper),
                modelsToDownload = listOf(whisper, juggernaut),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(whisper, juggernaut),
                        partialDownloads = emptyMap(),
                        allValid = false,
                        directoryError = true,
                    ),
                availableToRedownload = listOf(juggernaut),
                imageEditPackMemberSha256s = setOf(juggernaut.metadata.sha256),
            )

        val filtered =
            LocalImagePackDownloadPolicy.applyStartupDownloadPolicy(
                result = result,
                suppressImageGenerationSlot = false,
                suppressImageEditSlot = true,
            )

        assertTrue(filtered.scanResult.directoryError)
        assertFalse(filtered.scanResult.allValid)
        assertEquals(listOf(whisper), filtered.modelsToDownload)
        assertEquals(listOf(juggernaut), filtered.availableToRedownload)
    }

    @Test
    fun `applyStartupDownloadPolicy suppresses slot members and retains only essentials`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val juggernaut = ModelPackTestFixtures.juggernautDiffusionAsset()
        val juggernautQnn = ModelPackTestFixtures.juggernautQnnPackUtilityAsset()
        val result =
            DownloadModelsResult(
                allModels = mapOf(ModelType.IMAGE_EDIT to juggernaut),
                utilityAssets = listOf(whisper, juggernautQnn),
                modelsToDownload = listOf(whisper, juggernaut, juggernautQnn),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(whisper, juggernaut, juggernautQnn),
                        partialDownloads = emptyMap(),
                        allValid = false,
                    ),
                availableToRedownload = listOf(juggernaut),
                imageEditPackMemberSha256s = setOf(juggernaut.metadata.sha256, juggernautQnn.metadata.sha256),
            )

        val filtered =
            LocalImagePackDownloadPolicy.applyStartupDownloadPolicy(
                result = result,
                suppressImageGenerationSlot = false,
                suppressImageEditSlot = true,
            )

        assertTrue(filtered.allModels.isEmpty())
        assertEquals(listOf(whisper), filtered.utilityAssets)
        assertEquals(listOf(whisper), filtered.modelsToDownload)
        assertTrue(filtered.availableToRedownload.isEmpty())
    }
}
