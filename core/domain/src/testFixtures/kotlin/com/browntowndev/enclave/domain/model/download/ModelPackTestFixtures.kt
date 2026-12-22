package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry

object ModelPackTestFixtures {
    const val PACK_ID = "sd15-t2i"
    const val PACK_DISPLAY = "Stable Diffusion 1.5 (NPU)"
    const val DIFFUSION_FILE = "stable-diffusion-v1-5-Q4_0.gguf"
    const val DIFFUSION_SHA = LocalImageGenerationModelRegistry.SD15_QNN_SHA256
    const val SD15_CONFIG_ID = "sd15-local-config"
    const val SD15_CPU_PACK_ID = "sd15-cpu-pack"
    const val SD15_CPU_CONFIG_ID = "sd15-cpu-local-config"
    const val PACK_INCOMPLETE_MESSAGE =
        "Local image pack is not fully downloaded. Download all pack files from Local AI Models before assigning."
    const val WHISPER_SHA = "a03779c86df3323075f5e796cb2ce5029f00ec8869eee3fdfb897afe36c6d002"
    const val STANDALONE_OPTIONAL_FILE = "standalone-chat.gguf"
    const val STANDALONE_OPTIONAL_SHA = "standalone-chat-sha"
    const val TOTAL_MEMBERS = 1

    // SDXL pack fixtures (verified metadata from spec.md).
    const val SDXL_PACK_ID = "sdxl-t2i"
    const val SDXL_PACK_DISPLAY = "Stable Diffusion XL (NPU)"
    const val SDXL_DIFFUSION_FILE = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip"
    const val SDXL_DIFFUSION_SHA = LocalImageGenerationModelRegistry.SDXL_QNN_SHA256
    const val SDXL_CONFIG_ID = "sdxl-local-config"
    const val SD15_QNN_PACK_FILE = "AnythingV5_qnn2.28_8gen2.zip"
    const val SD15_QNN_PACK_SHA = "b744c6ec55cf8ce38b641e4b9a1d8d8c9c336f410dca01841be4fe52e290e33f"
    const val SDXL_QNN_PACK_FILE = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip"
    const val SDXL_QNN_PACK_SHA = "c0fcb6dfc0f036a9bc3904e42c6961d57a749fc1f57c34394c770b5754ae824c"

    // Juggernaut pack fixtures (verified metadata from juggernaut-xl-qnn spec).
    const val JUGGERNAUT_PACK_ID = "juggernaut-xl-t2i"
    const val JUGGERNAUT_PACK_DISPLAY = "Juggernaut XL (NPU)"
    const val JUGGERNAUT_DIFFUSION_FILE = "juggernaut_qnn2.28_8gen3.zip"
    const val JUGGERNAUT_DIFFUSION_SHA = LocalImageGenerationModelRegistry.JUGGERNAUT_XL_QNN_SHA256
    const val JUGGERNAUT_CONFIG_ID = "juggernaut-local-config"
    const val JUGGERNAUT_QNN_PACK_FILE = "juggernaut_qnn2.28_8gen3.zip"
    const val JUGGERNAUT_QNN_PACK_SHA = "b27231823434c4e4184a61f77401227264a5308c6846c6fc628c37583e76413c"

    val packMemberShas: Set<String> = parsedCatalog(includeWhisper = false).packMemberSha256sForSlot(ModelType.IMAGE_GENERATION)

    fun diffusionAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("sd15-diffusion"),
                    displayName = PACK_DISPLAY,
                    huggingFaceModelName = "gpustack/stable-diffusion-v1-5-GGUF",
                    remoteFileName = DIFFUSION_FILE,
                    localFileName = DIFFUSION_FILE,
                    sha256 = DIFFUSION_SHA,
                    sizeInBytes = 1_747_190_784L,
                    modelFileFormat = ModelFileFormat.GGUF,
                    source = DownloadSource.HUGGING_FACE,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId(SD15_CONFIG_ID),
                        localModelId = LocalModelId("sd15-diffusion"),
                        displayName = PACK_DISPLAY,
                        maxTokens = 0,
                        contextWindow = 0,
                        temperature = 0.0,
                        topP = 1.0,
                        topK = 1,
                        repetitionPenalty = 1.0,
                        systemPrompt = "",
                        defaultAssignments = listOf(ModelType.IMAGE_GENERATION),
                    ),
                ),
        )

    fun whisperAsset(): LocalModelAsset =
        utilityAsset(
            fileName = "ggml-base.en.bin",
            sha256 = WHISPER_SHA,
            sizeInBytes = 147_964_211L,
            utilityType = com.browntowndev.enclave.domain.model.config.UtilityType.WHISPER,
            format = ModelFileFormat.BIN,
        )

    fun standaloneOptionalAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("standalone-chat"),
                    huggingFaceModelName = "hf/standalone-chat",
                    remoteFileName = STANDALONE_OPTIONAL_FILE,
                    localFileName = STANDALONE_OPTIONAL_FILE,
                    sha256 = STANDALONE_OPTIONAL_SHA,
                    sizeInBytes = 100L,
                    modelFileFormat = ModelFileFormat.BIN,
                    requirement = CatalogAssetRequirement.OPTIONAL,
                ),
            configurations = emptyList(),
        )

    /**
     * Shared optional chat-model asset fixture (ENC-784), consolidating the former
     * per-module `optionalChatAsset()` copies. Defaults reproduce the former
     * `feature/download` copy; pass overrides for the fields on which the former
     * domain/application copies differed to reproduce those copies exactly.
     */
    fun optionalChatAsset(
        id: String = "chat-1",
        displayName: String = "Local Chat",
        huggingFaceModelName: String = "test/chat",
        remoteFileName: String = "chat.gguf",
        localFileName: String = "chat.gguf",
        sha256: String = "chat-sha",
        sizeInBytes: Long = 256L,
        modelFileFormat: ModelFileFormat = ModelFileFormat.GGUF,
        configurations: List<LocalModelConfiguration> = emptyList(),
    ): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId(id),
                    displayName = displayName,
                    huggingFaceModelName = huggingFaceModelName,
                    remoteFileName = remoteFileName,
                    localFileName = localFileName,
                    sha256 = sha256,
                    sizeInBytes = sizeInBytes,
                    modelFileFormat = modelFileFormat,
                    requirement = CatalogAssetRequirement.OPTIONAL,
                ),
            configurations = configurations,
        )

    /** Shared essential Whisper asset used by the download ViewModel suites. */
    fun essentialWhisperAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("whisper"),
                    displayName = "Speech Recognition",
                    huggingFaceModelName = "ggerganov/whisper.cpp",
                    remoteFileName = "ggml-base.en.bin",
                    localFileName = "ggml-base.en.bin",
                    sha256 = "whisper-sha",
                    sizeInBytes = 147_964_211L,
                    modelFileFormat = ModelFileFormat.BIN,
                    utilityType = com.browntowndev.enclave.domain.model.config.UtilityType.WHISPER,
                    requirement = CatalogAssetRequirement.ESSENTIAL,
                ),
            configurations = emptyList(),
        )

    /** Shared optional SDXL asset used by the download ViewModel suites. */
    fun optionalSdxlAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("sdxl-qnn"),
                    displayName = "Stable Diffusion XL (NPU)",
                    huggingFaceModelName = "xororz/sdxl-qnn",
                    remoteFileName = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                    localFileName = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                    sha256 = "sdxl-zip-sha",
                    sizeInBytes = 3_504_486_107L,
                    modelFileFormat = ModelFileFormat.BIN,
                    utilityType = com.browntowndev.enclave.domain.model.config.UtilityType.SDXL_QNN_PACK,
                    requirement = CatalogAssetRequirement.OPTIONAL,
                ),
            configurations = emptyList(),
        )

    fun vaeAsset(): LocalModelAsset =
        utilityAsset(
            fileName = "AnythingV5_qnn2.28_8gen2.zip",
            sha256 = "b744c6ec55cf8ce38b641e4b9a1d8d8c9c336f410dca01841be4fe52e290e33f",
            sizeInBytes = 1_057_820_237L,
            utilityType = com.browntowndev.enclave.domain.model.config.UtilityType.SD15_QNN_PACK,
            format = ModelFileFormat.BIN,
        )

    fun encoderAsset(): LocalModelAsset =
        utilityAsset(
            fileName = "encoder-test.bin",
            sha256 = "encoder-test-sha",
            sizeInBytes = 2000L,
            utilityType = com.browntowndev.enclave.domain.model.config.UtilityType.SD15_QNN_PACK,
            format = ModelFileFormat.BIN,
        )

    fun sd15Pack(): ModelPack =
        ModelPack(
            packId = PACK_ID,
            displayName = PACK_DISPLAY,
            slot = ModelType.IMAGE_GENERATION,
            members = listOf(ModelPackMember(ModelPackRole.DIFFUSION, diffusionAsset())),
        )

    fun sdxlDiffusionAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("sdxl-diffusion"),
                    displayName = SDXL_PACK_DISPLAY,
                    huggingFaceModelName = "xororz/sdxl-qnn",
                    remoteFileName = SDXL_DIFFUSION_FILE,
                    localFileName = SDXL_DIFFUSION_FILE,
                    sha256 = SDXL_DIFFUSION_SHA,
                    sizeInBytes = 3_504_486_107L,
                    modelFileFormat = ModelFileFormat.BIN,
                    source = DownloadSource.HUGGING_FACE,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId(SDXL_CONFIG_ID),
                        localModelId = LocalModelId("sdxl-diffusion"),
                        displayName = SDXL_PACK_DISPLAY,
                        maxTokens = 0,
                        contextWindow = 0,
                        temperature = 0.0,
                        topP = 1.0,
                        topK = 1,
                        repetitionPenalty = 1.0,
                        systemPrompt = "",
                        defaultAssignments = listOf(ModelType.IMAGE_GENERATION),
                    ),
                ),
        )

    /** SD1.5 QNN utility zip pack member (`sd15_qnn_pack`). */
    fun sd15QnnPackUtilityAsset(): LocalModelAsset =
        utilityAsset(
            fileName = SD15_QNN_PACK_FILE,
            sha256 = SD15_QNN_PACK_SHA,
            sizeInBytes = 1_057_820_237L,
            utilityType = com.browntowndev.enclave.domain.model.config.UtilityType.SD15_QNN_PACK,
            format = ModelFileFormat.BIN,
        )

    /** SDXL QNN utility zip pack member (`sdxl_qnn_pack`). */
    fun sdxlQnnPackUtilityAsset(): LocalModelAsset =
        utilityAsset(
            fileName = SDXL_QNN_PACK_FILE,
            sha256 = SDXL_QNN_PACK_SHA,
            sizeInBytes = 3_504_486_107L,
            utilityType = com.browntowndev.enclave.domain.model.config.UtilityType.SDXL_QNN_PACK,
            format = ModelFileFormat.BIN,
        )

    fun sdxlPack(): ModelPack =
        ModelPack(
            packId = SDXL_PACK_ID,
            displayName = SDXL_PACK_DISPLAY,
            slot = ModelType.IMAGE_GENERATION,
            members =
                listOf(
                    ModelPackMember(ModelPackRole.DIFFUSION, sdxlDiffusionAsset()),
                    ModelPackMember(ModelPackRole.TEXT_ENCODER, sdxlQnnPackUtilityAsset()),
                ),
        )

    /**
     * Catalog carrying BOTH the SD1.5 and SDXL image-generation packs with their QNN utility members,
     * so download-slice scenarios can exercise per-pack inclusion / suppression.
     */
    fun juggernautDiffusionAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("juggernaut-diffusion"),
                    displayName = JUGGERNAUT_PACK_DISPLAY,
                    huggingFaceModelName = "xororz/sdxl-qnn",
                    remoteFileName = JUGGERNAUT_DIFFUSION_FILE,
                    localFileName = JUGGERNAUT_DIFFUSION_FILE,
                    sha256 = JUGGERNAUT_DIFFUSION_SHA,
                    sizeInBytes = 3_747_687_306L,
                    modelFileFormat = ModelFileFormat.BIN,
                    source = DownloadSource.HUGGING_FACE,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId(JUGGERNAUT_CONFIG_ID),
                        localModelId = LocalModelId("juggernaut-diffusion"),
                        displayName = JUGGERNAUT_PACK_DISPLAY,
                        maxTokens = 0,
                        contextWindow = 0,
                        temperature = 0.0,
                        topP = 1.0,
                        topK = 1,
                        repetitionPenalty = 1.0,
                        systemPrompt = "",
                        defaultAssignments = listOf(ModelType.IMAGE_EDIT),
                    ),
                ),
        )

    fun juggernautQnnPackUtilityAsset(): LocalModelAsset =
        utilityAsset(
            fileName = JUGGERNAUT_QNN_PACK_FILE,
            sha256 = JUGGERNAUT_QNN_PACK_SHA,
            sizeInBytes = 3_747_687_306L,
            utilityType = com.browntowndev.enclave.domain.model.config.UtilityType.JUGGERNAUT_XL_QNN_PACK,
            format = ModelFileFormat.BIN,
        )

    fun juggernautPack(): ModelPack =
        ModelPack(
            packId = JUGGERNAUT_PACK_ID,
            displayName = JUGGERNAUT_PACK_DISPLAY,
            slot = ModelType.IMAGE_EDIT,
            members =
                listOf(
                    ModelPackMember(ModelPackRole.DIFFUSION, juggernautDiffusionAsset()),
                    ModelPackMember(ModelPackRole.TEXT_ENCODER, juggernautQnnPackUtilityAsset()),
                ),
        )

    fun parsedCatalogWithAllThreeImagePacks(): ParsedModelCatalog =
        ParsedModelCatalog(
            assets =
                listOf(
                    diffusionAsset(),
                    sd15QnnPackUtilityAsset(),
                    sdxlDiffusionAsset(),
                    sdxlQnnPackUtilityAsset(),
                    juggernautDiffusionAsset(),
                    juggernautQnnPackUtilityAsset(),
                ),
            packs =
                listOf(
                    ModelPack(
                        packId = PACK_ID,
                        displayName = PACK_DISPLAY,
                        slot = ModelType.IMAGE_GENERATION,
                        members =
                            listOf(
                                ModelPackMember(ModelPackRole.DIFFUSION, diffusionAsset()),
                                ModelPackMember(ModelPackRole.TEXT_ENCODER, sd15QnnPackUtilityAsset()),
                            ),
                    ),
                    sdxlPack(),
                    juggernautPack(),
                ),
        )

    fun parsedCatalogWithSdxl(): ParsedModelCatalog =
        ParsedModelCatalog(
            assets =
                listOf(
                    diffusionAsset(),
                    sd15QnnPackUtilityAsset(),
                    sdxlDiffusionAsset(),
                    sdxlQnnPackUtilityAsset(),
                ),
            packs =
                listOf(
                    ModelPack(
                        packId = PACK_ID,
                        displayName = PACK_DISPLAY,
                        slot = ModelType.IMAGE_GENERATION,
                        members =
                            listOf(
                                ModelPackMember(ModelPackRole.DIFFUSION, diffusionAsset()),
                                ModelPackMember(ModelPackRole.TEXT_ENCODER, sd15QnnPackUtilityAsset()),
                            ),
                    ),
                    sdxlPack(),
                ),
        )

    fun parsedCatalog(
        includeWhisper: Boolean = true,
        includePack: Boolean = true,
    ): ParsedModelCatalog {
        val assets =
            buildList {
                add(diffusionAsset())
                if (includeWhisper) add(whisperAsset())
            }
        val packs = if (includePack) listOf(sd15Pack()) else emptyList()
        return ParsedModelCatalog(assets = assets, packs = packs)
    }

    private fun utilityAsset(
        fileName: String,
        sha256: String,
        sizeInBytes: Long,
        utilityType: com.browntowndev.enclave.domain.model.config.UtilityType,
        format: ModelFileFormat,
    ): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("utility-$fileName"),
                    displayName = "",
                    huggingFaceModelName = "hf/$fileName",
                    remoteFileName = fileName,
                    localFileName = fileName,
                    sha256 = sha256,
                    sizeInBytes = sizeInBytes,
                    modelFileFormat = format,
                    source = DownloadSource.HUGGING_FACE,
                    utilityType = utilityType,
                ),
            configurations = emptyList(),
        )
}