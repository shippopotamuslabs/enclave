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
        val chat =
            chatAsset()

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

    @Test
    fun `buildPlan preserves existing essentials and handles blank remoteFileName and shared mmproj artifacts`() {
        val presentEssential =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("present-title"),
                        displayName = "Title",
                        huggingFaceModelName = "test/title",
                        remoteFileName = "title.onnx",
                        localFileName = "title.onnx",
                        sha256 = "present-title-sha",
                        sizeInBytes = 100L,
                        modelFileFormat = ModelFileFormat.ONNX,
                        utilityType =
                            com.browntowndev.enclave.domain.model.config.UtilityType.TITLE_GENERATOR_ENCODER,
                        requirement = CatalogAssetRequirement.ESSENTIAL,
                    ),
                configurations = emptyList(),
            )
        val blankRemoteOptional =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("blank-remote"),
                        displayName = "Local Custom",
                        huggingFaceModelName = "test/custom",
                        remoteFileName = "",
                        localFileName = "custom-local.gguf",
                        sha256 = "custom-sha",
                        sizeInBytes = 250L,
                        modelFileFormat = ModelFileFormat.GGUF,
                        requirement = CatalogAssetRequirement.OPTIONAL,
                    ),
                configurations = emptyList(),
            )
        val sdxlVariant1 =
            ModelPackTestFixtures.sdxlDiffusionAsset().let { asset ->
                asset.copy(
                    metadata =
                        asset.metadata.copy(
                            sha256 = "sdxl-v1-sha",
                            sizeInBytes = 1_000L,
                            isMultimodal = true,
                            mmprojRemoteFileName = "shared-mmproj.gguf",
                            mmprojLocalFileName = "shared-mmproj.gguf",
                            mmprojSha256 = "mmproj-sha",
                            mmprojSizeInBytes = 300L,
                        ),
                )
            }
        val sdxlVariant2 =
            ModelPackTestFixtures.sdxlQnnPackUtilityAsset().let { asset ->
                asset.copy(
                    metadata =
                        asset.metadata.copy(
                            sha256 = "sdxl-v2-sha",
                            sizeInBytes = 2_000L,
                            isMultimodal = true,
                            mmprojRemoteFileName = "shared-mmproj.gguf",
                            mmprojLocalFileName = "shared-mmproj.gguf",
                            mmprojSha256 = "mmproj-sha",
                            mmprojSizeInBytes = 300L,
                        ),
                )
            }
        val result =
            DownloadModelsResult(
                allModels = mapOf(ModelType.DEFAULT to presentEssential),
                utilityAssets = listOf(presentEssential),
                modelsToDownload = listOf(blankRemoteOptional, sdxlVariant1, sdxlVariant2),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(blankRemoteOptional, sdxlVariant1, sdxlVariant2),
                        partialDownloads = emptyMap(),
                        allValid = false,
                    ),
            )

        val plan = DownloadScreenPlanner.buildPlan(result)
        assertEquals(mapOf(ModelType.DEFAULT to presentEssential), plan.essentialModelsResult.allModels)
        assertEquals(listOf(presentEssential), plan.essentialModelsResult.utilityAssets)
        assertTrue(plan.essentialModelsResult.scanResult.allValid)
        assertEquals(listOf("asset:custom-local.gguf", LocalImagePackIds.SDXL), plan.optionalPacks.map { it.packId })
        assertEquals(3_300L, plan.optionalPacks.first { it.packId == LocalImagePackIds.SDXL }.totalBytes)
    }

    @Test
    fun `sliceForAssets marks valid non-empty slice true and does not take fast path on duplicate non-covering target list`() {
        val assetA = ModelPackTestFixtures.whisperAsset()
        val assetB =
            chatAsset()
        val result =
            DownloadModelsResult(
                allModels = emptyMap(),
                utilityAssets = emptyList(),
                modelsToDownload = listOf(assetA, assetB),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(assetB),
                        partialDownloads = emptyMap(),
                        allValid = false,
                    ),
            )

        val validSlice = DownloadScreenPlanner.sliceForAssets(result, listOf(assetA))
        assertTrue(validSlice.scanResult.allValid)

        val dupSlice = DownloadScreenPlanner.sliceForAssets(result, listOf(assetA, assetA))
        assertEquals(listOf(assetA), dupSlice.modelsToDownload)
        assertTrue(dupSlice.scanResult.allValid)
    }

    @Test
    fun `buildPlan offers optionals carried in optionalModelsToDownload when demand is essentials-only`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val sdxlQnnUtility = ModelPackTestFixtures.sdxlQnnPackUtilityAsset()
        val chat =
            chatAsset()
        // Returning sign-in production shape (ENC-910): startup demand is essentials-only.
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
                    ),
                optionalModelsToDownload = listOf(sdxlQnnUtility, chat),
            )

        val plan = DownloadScreenPlanner.buildPlan(result)

        assertTrue(plan.hasMissingEssentials)
        assertEquals(listOf(whisper), plan.essentialModelsResult.modelsToDownload)
        assertEquals(listOf(LocalImagePackIds.SDXL, "asset:chat.gguf"), plan.optionalPacks.map { it.packId })
    }

    @Test
    fun `buildPlan does not offer installed optionals`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val chat =
            chatAsset()
        val result =
            DownloadModelsResult(
                allModels = mapOf(ModelType.MAIN to chat),
                utilityAssets = listOf(whisper),
                modelsToDownload = listOf(whisper),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(whisper),
                        partialDownloads = emptyMap(),
                        allValid = false,
                    ),
            )

        val plan = DownloadScreenPlanner.buildPlan(result)

        assertTrue(plan.optionalPacks.isEmpty())
    }

    @Test
    fun `sliceForAssets restores carried optionals into missing and utility assets`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val sdxlQnnUtility = ModelPackTestFixtures.sdxlQnnPackUtilityAsset()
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
                    ),
                optionalModelsToDownload = listOf(sdxlQnnUtility),
            )

        val slice = DownloadScreenPlanner.sliceForAssets(result, listOf(sdxlQnnUtility))

        assertEquals(listOf(sdxlQnnUtility), slice.modelsToDownload)
        assertEquals(listOf(sdxlQnnUtility), slice.utilityAssets)
        assertEquals(listOf(sdxlQnnUtility), slice.scanResult.missingModels)
        assertEquals(
            listOf(ModelPackTestFixtures.SDXL_QNN_PACK_FILE),
            slice.scanResult.missingOrInvalidFileNames,
        )
        assertFalse(slice.scanResult.allValid)
        assertTrue(slice.optionalModelsToDownload.isEmpty())
    }

    @Test
    fun `sliceForAssets keeps scan verdict for a carried optional already judged invalid`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val sdxlQnnUtility = ModelPackTestFixtures.sdxlQnnPackUtilityAsset()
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
                        invalidModels = listOf(sdxlQnnUtility),
                    ),
                optionalModelsToDownload = listOf(sdxlQnnUtility),
            )

        val slice = DownloadScreenPlanner.sliceForAssets(result, listOf(sdxlQnnUtility))

        // The scan already judged this carried optional invalid, so it is not restored
        // as missing; the scan verdict wins.
        assertEquals(listOf(sdxlQnnUtility), slice.scanResult.invalidModels)
        assertTrue(slice.scanResult.missingModels.isEmpty())
        assertFalse(slice.scanResult.allValid)
    }

    @Test
    fun `sliceForAssets keeps only target missingOrInvalidFileNames`() {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val chat = chatAsset()
        val result =
            DownloadModelsResult(
                allModels = emptyMap(),
                utilityAssets = emptyList(),
                modelsToDownload = listOf(whisper, chat),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(whisper, chat),
                        partialDownloads = emptyMap(),
                        allValid = false,
                        missingOrInvalidFileNames =
                            listOf(
                                whisper.metadata.localFileName,
                                chat.metadata.localFileName,
                                "unrelated.bin",
                            ),
                    ),
            )

        val slice = DownloadScreenPlanner.sliceForAssets(result, listOf(whisper))

        assertEquals(listOf(whisper), slice.scanResult.missingModels)
        assertEquals(listOf(whisper.metadata.localFileName), slice.scanResult.missingOrInvalidFileNames)
    }

    private fun chatAsset(): LocalModelAsset =
        ModelPackTestFixtures.optionalChatAsset(
            id = "chat",
            displayName = "Chat Model",
            sizeInBytes = 512L,
        )
}
