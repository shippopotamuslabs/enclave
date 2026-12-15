package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DownloadScreenPolicyTest {
    @Test
    fun `buildPlan separates essentials from optionals and groups pack members without double counting shared zips`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val sdxlDiffusion = ModelPackTestFixtures.sdxlDiffusionAsset()
        val sdxlQnnUtility = ModelPackTestFixtures.sdxlQnnPackUtilityAsset()
        val chat = optionalChatAsset()

        val result =
            DownloadModelsResult(
                allModels =
                    mapOf(
                        ModelType.MAIN to chat,
                        ModelType.IMAGE_GENERATION to sdxlDiffusion,
                    ),
                utilityAssets = listOf(whisper, sdxlQnnUtility),
                modelsToDownload = listOf(whisper, sdxlDiffusion, sdxlQnnUtility, chat),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(whisper, chat),
                        partialDownloads = mapOf(chat.metadata.localFileName to 128L, whisper.metadata.localFileName to 64L),
                        invalidModels = listOf(sdxlDiffusion),
                        localZipInstallModels = listOf(sdxlQnnUtility),
                        allValid = false,
                    ),
            )

        val plan = DownloadScreenPlanner.buildPlan(result)

        assertTrue(plan.hasMissingEssentials)
        assertEquals(listOf(whisper), plan.essentialModelsResult.modelsToDownload)
        assertEquals(listOf(whisper), plan.essentialModelsResult.utilityAssets)
        assertTrue(plan.essentialModelsResult.allModels.isEmpty())
        assertEquals(mapOf(whisper.metadata.localFileName to 64L), plan.essentialModelsResult.scanResult.partialDownloads)

        assertEquals(2, plan.optionalPacks.size)
        val sdxlPack = plan.optionalPacks[0]
        assertEquals(LocalImagePackIds.SDXL, sdxlPack.packId)
        assertEquals(ModelPackTestFixtures.SDXL_PACK_DISPLAY, sdxlPack.displayName)
        assertEquals(1, sdxlPack.assets.size)
        assertEquals(3_504_486_107L, sdxlPack.totalBytes)

        val chatPack = plan.optionalPacks[1]
        assertEquals("asset:chat.gguf", chatPack.packId)
        assertEquals("Chat Model", chatPack.displayName)
        assertEquals(512L, chatPack.totalBytes)
    }

    @Test
    fun `sliceForAssets preserves directoryError and returns original result for identical slice`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val result =
            DownloadModelsResult(
                allModels = emptyMap(),
                utilityAssets = listOf(whisper),
                modelsToDownload = listOf(whisper),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(whisper),
                        partialDownloads = emptyMap(),
                        allValid = false,
                        directoryError = true,
                    ),
            )

        assertEquals(result, DownloadScreenPlanner.sliceForAssets(result, listOf(whisper)))

        val emptySlice = DownloadScreenPlanner.sliceForAssets(result, emptyList())
        assertTrue(emptySlice.modelsToDownload.isEmpty())
        assertTrue(emptySlice.scanResult.directoryError)
        assertFalse(emptySlice.scanResult.allValid)
    }

    @Test
    fun `canLeaveDownloadScreen and shouldAutoNavigate enforce essential gating and optional containment`() {
        assertFalse(
            DownloadScreenPlanner.canLeaveDownloadScreen(
                essentialsStatus = DownloadStatus.DOWNLOADING,
                hasMissingEssentials = true,
                hasInitialError = false,
            ),
        )
        assertFalse(
            DownloadScreenPlanner.canLeaveDownloadScreen(
                essentialsStatus = DownloadStatus.ERROR,
                hasMissingEssentials = true,
                hasInitialError = false,
            ),
        )
        assertFalse(
            DownloadScreenPlanner.canLeaveDownloadScreen(
                essentialsStatus = DownloadStatus.READY,
                hasMissingEssentials = false,
                hasInitialError = true,
            ),
        )
        assertTrue(
            DownloadScreenPlanner.canLeaveDownloadScreen(
                essentialsStatus = DownloadStatus.READY,
                hasMissingEssentials = true,
                hasInitialError = false,
            ),
        )
        assertTrue(
            DownloadScreenPlanner.canLeaveDownloadScreen(
                essentialsStatus = DownloadStatus.IDLE,
                hasMissingEssentials = false,
                hasInitialError = false,
            ),
        )
        assertTrue(DownloadScreenPlanner.shouldAutoNavigate(hasOptionalPacks = false, canLeave = true))
        assertFalse(DownloadScreenPlanner.shouldAutoNavigate(hasOptionalPacks = true, canLeave = true))
    }

    private fun optionalChatAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("chat"),
                    displayName = "Chat Model",
                    huggingFaceModelName = "test/chat",
                    remoteFileName = "chat.gguf",
                    localFileName = "chat.gguf",
                    sha256 = "chat-sha",
                    sizeInBytes = 512L,
                    modelFileFormat = ModelFileFormat.GGUF,
                    requirement = CatalogAssetRequirement.OPTIONAL,
                ),
            configurations = emptyList(),
        )
}
