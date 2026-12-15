package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StableDiffusionSd15T2iRedTest {
    @Test
    fun sdt2i_015_settingsSelectionSurfacesSd15AsLocalImageGenerationOption() {
        val assignment =
            DefaultModelAssignment(
                modelType = ModelType.IMAGE_GENERATION,
                localConfigId = LocalModelConfigurationId("sd15-local-config"),
                displayName = "Stable Diffusion 1.5",
                providerName = "On-Device",
            )
        val ui = assignment.toUi(isMultimodal = false)
        assertEquals(ModelSourceUi.ON_DEVICE, ui.source)
        assertEquals("Stable Diffusion 1.5", ui.currentModelName)
    }

    @Test
    fun imageGenerationSelectionOnlySurfacesSupportedLocalDiffusionAssets() {
        val mapper = LocalModelAssetUiMapper()
        val bonsai = mapper.map(localAsset("bonsai", LocalImageGenerationModelRegistry.SD15_QNN_SHA256))
        val chatModel = mapper.map(localAsset("chat", "ordinary-chat-model-sha"))

        val selectable =
            selectableLocalAssetsForSlot(
                modelType = ModelTypeUi.IMAGE_GENERATION,
                assets = listOf(chatModel, bonsai),
            )

        assertTrue(bonsai.isImageGenerationCapable)
        assertFalse(chatModel.isImageGenerationCapable)
        assertEquals(listOf(bonsai), selectable)
    }

    @Test
    fun imageGenerationSelectionSurfacesSd15EvenWhenPersistedConfigDropsAssignments() {
        // The local registry persists configs without defaultAssignments, so the mapper must
        // backfill the slot from the descriptor or SD1.5/SDXL vanish from the assignment options.
        val mapper = LocalModelAssetUiMapper()
        val sd15 = mapper.map(localAsset("sd15", LocalImageGenerationModelRegistry.SD15_QNN_SHA256, assignments = emptyList()))

        assertTrue(sd15.isImageGenerationCapable)
        assertTrue(sd15.configurations.any { ModelType.IMAGE_GENERATION.toAssignmentUi() in it.defaultAssignments })

        val selectable =
            selectableLocalAssetsForSlot(
                modelType = ModelTypeUi.IMAGE_GENERATION,
                assets = listOf(sd15),
            )
        assertEquals(listOf(sd15), selectable)
    }

    @Test
    fun juggernautIsAssignableToBothImageEditAndImageGeneration() {
        val mapper = LocalModelAssetUiMapper()
        val juggernaut =
            mapper.map(localAsset("juggernaut", LocalImageGenerationModelRegistry.JUGGERNAUT_XL_QNN_SHA256, assignments = emptyList()))

        assertEquals(
            listOf(juggernaut),
            selectableLocalAssetsForSlot(modelType = ModelTypeUi.IMAGE_EDIT, assets = listOf(juggernaut)),
        )
        assertEquals(
            listOf(juggernaut),
            selectableLocalAssetsForSlot(modelType = ModelTypeUi.IMAGE_GENERATION, assets = listOf(juggernaut)),
        )
    }

    @Test
    fun sdxlIsAssignableToBothImageGenerationAndImageEdit() {
        val mapper = LocalModelAssetUiMapper()
        val sdxl =
            mapper.map(localAsset("sdxl", LocalImageGenerationModelRegistry.SDXL_QNN_SHA256, assignments = emptyList()))

        assertEquals(
            listOf(sdxl),
            selectableLocalAssetsForSlot(modelType = ModelTypeUi.IMAGE_GENERATION, assets = listOf(sdxl)),
        )
        assertEquals(
            listOf(sdxl),
            selectableLocalAssetsForSlot(modelType = ModelTypeUi.IMAGE_EDIT, assets = listOf(sdxl)),
        )
    }

    @Test
    fun textModelSlotsExcludeLocalDiffusionAssets() {
        val mapper = LocalModelAssetUiMapper()
        val juggernaut =
            mapper.map(localAsset("juggernaut", LocalImageGenerationModelRegistry.JUGGERNAUT_XL_QNN_SHA256, assignments = emptyList()))
        val bonsai = mapper.map(localAsset("bonsai", LocalImageGenerationModelRegistry.SD15_QNN_SHA256, assignments = emptyList()))
        val chatModel = mapper.map(localAsset("chat", "ordinary-chat-model-sha"))
        val assets = listOf(juggernaut, bonsai, chatModel)

        listOf(
            ModelTypeUi.FAST,
            ModelTypeUi.THINKING,
            ModelTypeUi.MAIN,
            ModelTypeUi.DRAFT_ONE,
            ModelTypeUi.DRAFT_TWO,
            ModelTypeUi.FINAL_SYNTHESIS,
        ).forEach { modelType ->
            val selectable = selectableLocalAssetsForSlot(modelType = modelType, assets = assets)
            assertEquals(
                listOf(chatModel),
                selectable,
                "Diffusion assets should be hidden from $modelType assignment options",
            )
        }
    }

    @Test
    fun sdxlAssetWithStaleShaIsExcludedFromChatSlotsAndIncludedInImageSlots() {
        // Regression (ENC-867): the installed SDXL row can carry a SHA that no
        // longer matches the registry pin (v1.0.3 shipped a stale pin), so the
        // mapper cannot flag it image-capable. The picker must still treat it
        // as an image-generation model via its catalog config identity.
        val mapper = LocalModelAssetUiMapper()
        val sdxlDrift =
            mapper.map(
                localAsset(
                    "sdxl-drift",
                    "stale-pin-sha",
                    assignments = emptyList(),
                    configId = ModelPackTestFixtures.SDXL_CONFIG_ID,
                ),
            )
        val chatModel = mapper.map(localAsset("chat", "ordinary-chat-model-sha"))
        assertFalse(sdxlDrift.isImageGenerationCapable)

        listOf(
            ModelTypeUi.FAST,
            ModelTypeUi.THINKING,
            ModelTypeUi.DRAFT_ONE,
            ModelTypeUi.DRAFT_TWO,
            ModelTypeUi.MAIN,
            ModelTypeUi.FINAL_SYNTHESIS,
        ).forEach { modelType ->
            val selectable = selectableLocalAssetsForSlot(modelType = modelType, assets = listOf(sdxlDrift, chatModel))
            assertEquals(
                listOf(chatModel),
                selectable,
                "SDXL asset with stale SHA should be hidden from $modelType assignment options",
            )
        }

        listOf(ModelTypeUi.IMAGE_GENERATION, ModelTypeUi.IMAGE_EDIT).forEach { modelType ->
            assertEquals(
                listOf(sdxlDrift),
                selectableLocalAssetsForSlot(modelType = modelType, assets = listOf(chatModel, sdxlDrift)),
                "SDXL asset with stale SHA should remain assignable to $modelType",
            )
        }
    }

    @Test
    fun sd15AssetWithStaleShaStaysImageGenerationOnly() {
        val mapper = LocalModelAssetUiMapper()
        val sd15Drift =
            mapper.map(
                localAsset(
                    "sd15-drift",
                    "stale-pin-sha",
                    assignments = emptyList(),
                    configId = ModelPackTestFixtures.SD15_CONFIG_ID,
                ),
            )

        assertEquals(
            listOf(sd15Drift),
            selectableLocalAssetsForSlot(modelType = ModelTypeUi.IMAGE_GENERATION, assets = listOf(sd15Drift)),
        )
        assertTrue(
            selectableLocalAssetsForSlot(modelType = ModelTypeUi.IMAGE_EDIT, assets = listOf(sd15Drift)).isEmpty(),
        )
        assertTrue(
            selectableLocalAssetsForSlot(modelType = ModelTypeUi.FAST, assets = listOf(sd15Drift)).isEmpty(),
        )
    }

    @Test
    fun sd15CpuAssetWithStaleShaIsExcludedFromChatSlotsAndIncludedInImageGeneration() {
        // The registry's fourth descriptor (SD15 CPU) must be recognized as diffusion
        // via its catalog config id even when the persisted SHA matches no pin, or a
        // stale-SHA CPU asset would leak into chat pickers (ENC-867 review).
        val mapper = LocalModelAssetUiMapper()
        val sd15CpuDrift =
            mapper.map(
                localAsset(
                    "sd15-cpu-drift",
                    "stale-pin-sha",
                    assignments = emptyList(),
                    configId = ModelPackTestFixtures.SD15_CPU_CONFIG_ID,
                ),
            )
        val chatModel = mapper.map(localAsset("chat", "ordinary-chat-model-sha"))
        assertFalse(sd15CpuDrift.isImageGenerationCapable)
        assertEquals(ModelPackTestFixtures.SD15_CPU_PACK_ID, sd15CpuDrift.imageGenerationPackId)

        listOf(
            ModelTypeUi.FAST,
            ModelTypeUi.THINKING,
            ModelTypeUi.DRAFT_ONE,
            ModelTypeUi.DRAFT_TWO,
            ModelTypeUi.MAIN,
            ModelTypeUi.FINAL_SYNTHESIS,
        ).forEach { modelType ->
            val selectable = selectableLocalAssetsForSlot(modelType = modelType, assets = listOf(sd15CpuDrift, chatModel))
            assertEquals(
                listOf(chatModel),
                selectable,
                "SD15 CPU asset with stale SHA should be hidden from $modelType assignment options",
            )
        }

        assertEquals(
            listOf(sd15CpuDrift),
            selectableLocalAssetsForSlot(modelType = ModelTypeUi.IMAGE_GENERATION, assets = listOf(chatModel, sd15CpuDrift)),
            "SD15 CPU asset with stale SHA should remain assignable to IMAGE_GENERATION",
        )
        assertTrue(
            selectableLocalAssetsForSlot(modelType = ModelTypeUi.IMAGE_EDIT, assets = listOf(sd15CpuDrift)).isEmpty(),
            "SD15 CPU asset should not serve IMAGE_EDIT",
        )
    }

    @Test
    fun applyLocalImageAssignmentEligibility_hidesBlockedSd15AndSdxlFromAssignmentOptions() {
        val mapper = LocalModelAssetUiMapper()
        val sd15 = mapper.map(ModelPackTestFixtures.diffusionAsset())
        val sdxl = mapper.map(ModelPackTestFixtures.sdxlDiffusionAsset())
        val blockedPacks =
            listOf(
                ModelPackUi(
                    packId = ModelPackTestFixtures.PACK_ID,
                    displayName = ModelPackTestFixtures.PACK_DISPLAY,
                    completenessLabel = "0/2",
                    installedCount = 0,
                    totalCount = 2,
                    showDownloadAction = false,
                    isDiffusionSoftDeleted = false,
                    disabledReason = "Insufficient RAM for local diffusion (need >= 8 GiB).",
                    isEligible = false,
                ),
                ModelPackUi(
                    packId = ModelPackTestFixtures.SDXL_PACK_ID,
                    displayName = ModelPackTestFixtures.SDXL_PACK_DISPLAY,
                    completenessLabel = "0/2",
                    installedCount = 0,
                    totalCount = 2,
                    showDownloadAction = false,
                    isDiffusionSoftDeleted = false,
                    disabledReason = "Insufficient RAM for local diffusion (need >= 8 GiB).",
                    isEligible = false,
                ),
            )

        val filtered =
            applyLocalImageAssignmentEligibility(
                assets = listOf(sd15, sdxl),
                modelPacks = blockedPacks,
            )
        val selectable =
            selectableLocalAssetsForSlot(
                modelType = ModelTypeUi.IMAGE_GENERATION,
                assets = filtered,
                modelPacks = blockedPacks,
            )

        assertTrue(selectable.isEmpty())
    }

    private fun localAsset(
        id: String,
        sha256: String,
        assignments: List<ModelType>? = null,
        configId: String = "$id-config",
    ): LocalModelAsset {
        val modelId = LocalModelId(id)
        return LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = modelId,
                    displayName = id,
                    huggingFaceModelName = "local/$id",
                    remoteFileName = "$id.gguf",
                    localFileName = "$id.gguf",
                    sha256 = sha256,
                    sizeInBytes = 100L,
                    modelFileFormat = ModelFileFormat.GGUF,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId(configId),
                        localModelId = modelId,
                        displayName = "Default",
                        maxTokens = 512,
                        contextWindow = 4096,
                        temperature = 0.7,
                        topP = 0.95,
                        topK = 40,
                        repetitionPenalty = 1.0,
                        systemPrompt = "",
                        defaultAssignments =
                            assignments
                                ?: if (sha256 == LocalImageGenerationModelRegistry.SD15_QNN_SHA256) {
                                    listOf(ModelType.IMAGE_GENERATION)
                                } else {
                                    emptyList()
                                },
                    ),
                ),
        )
    }
}
