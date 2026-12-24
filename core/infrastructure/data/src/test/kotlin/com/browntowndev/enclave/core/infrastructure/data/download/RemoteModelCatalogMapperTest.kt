package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class RemoteModelCatalogMapperTest {
    @Test
    fun mapAsset_mapsWireStringsToDomainEnumsAndIds() {
        val dto =
            RemoteModelAssetDto(
                displayName = "Test Model",
                fileName = "model.litertlm",
                sha256 = "abc123",
                modelFileFormat = "LITERT",
                source = "HF_PROXY",
                utilityType = "whisper",
                configurations =
                    listOf(
                        RemoteModelConfigurationDto(
                            configId = "config-main-1",
                            displayName = "Test Model",
                            systemPrompt = "Hi",
                            temperature = 0.7,
                            topK = 40,
                            topP = 0.95,
                            repetitionPenalty = 1.1,
                            maxTokens = 2048,
                            contextWindow = 4096,
                            defaultAssignments = listOf("main", "fast"),
                        ),
                    ),
            )

        val asset = RemoteModelCatalogMapper.mapAsset(dto)!!

        assertEquals(ModelFileFormat.LITERT_ALIAS, asset.modelFileFormat)
        assertEquals(DownloadSource.HUGGING_FACE_PROXY, asset.source)
        assertEquals(UtilityType.WHISPER, asset.utilityType)
        val config = asset.configurations.single()
        assertEquals(LocalModelConfigurationId("config-main-1"), config.configId)
        // ENC-654: legacy "fast" assignment wire value collapses to DEFAULT.
        assertEquals(listOf(ModelType.MAIN, ModelType.DEFAULT), config.defaultAssignments)
    }

    @Test
    fun mapConfiguration_mapsLegacyFastAndThinkingAssignmentsToDefault() {
        val config =
            RemoteModelCatalogMapper.mapConfiguration(
                RemoteModelConfigurationDto(
                    configId = "config-thinking-1",
                    displayName = "Thinking Model",
                    systemPrompt = "Think deeply.",
                    temperature = 0.05,
                    topK = 50,
                    topP = 0.9,
                    repetitionPenalty = 1.05,
                    maxTokens = 2048,
                    contextWindow = 8192,
                    defaultAssignments = listOf("thinking", "fast"),
                ),
            )

        assertEquals(
            listOf(ModelType.DEFAULT, ModelType.DEFAULT),
            config.defaultAssignments,
        )
    }

    @Test
    fun mapAsset_carriesHuggingFaceRevision_andTreatsBlankAsAbsent() {
        val revision = "0123456789abcdef0123456789abcdef01234567"
        val pinned =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(
                    fileName = "model.gguf",
                    sha256 = "abc123",
                    huggingFaceRevision = revision,
                ),
            )!!
        assertEquals(revision, pinned.huggingFaceRevision)

        val padded =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(
                    fileName = "model.gguf",
                    sha256 = "abc123",
                    huggingFaceRevision = "  $revision ",
                ),
            )!!
        assertEquals(revision, padded.huggingFaceRevision)

        val legacy =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "model.gguf", sha256 = "abc123"),
            )!!
        assertEquals(null, legacy.huggingFaceRevision)

        val blank =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(
                    fileName = "model.gguf",
                    sha256 = "abc123",
                    huggingFaceRevision = "  ",
                ),
            )!!
        assertEquals(null, blank.huggingFaceRevision)
    }

    @Test
    fun mapAsset_preservesNullFormatAndUtilityType() {
        val asset =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "model.gguf", sha256 = "abc123"),
            )!!

        assertEquals(null, asset.modelFileFormat)
        assertEquals(null, asset.utilityType)
        assertEquals(DownloadSource.HUGGING_FACE, asset.source)
        assertEquals(0, asset.configurations.size)
    }

    @Test
    fun mapPack_mapsSlotAndMemberUtilityType() {
        val pack =
            RemoteModelCatalogMapper.mapPack(
                RemoteModelPackDto(
                    packId = "pack-1",
                    displayName = "Pack",
                    slot = "image_generation",
                    members =
                        listOf(
                            RemoteModelPackMemberDto(
                                role = "text_encoder",
                                fileName = "pack.zip",
                                utilityType = "onnx_model",
                            ),
                        ),
                ),
            )!!

        assertEquals(ModelType.IMAGE_GENERATION, pack.slot)
        assertEquals(UtilityType.ONNX_MODEL, pack.members.single().utilityType)
    }

    @Test
    fun mapAsset_rejectsUnknownEnumWireValues() {
        assertThrows(IllegalArgumentException::class.java) {
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "model.gguf", sha256 = "abc123", source = "S3"),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "model.gguf", sha256 = "abc123", modelFileFormat = "ZIP"),
            )
        }
    }

    @Test
    fun mapAsset_returnsNullForUnknownUtilityType() {
        val asset =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "model.gguf", sha256 = "abc123", utilityType = "bogus"),
            )

        assertEquals(null, asset)
    }

    @Test
    fun mapPack_dropsWholePackWhenAnyMemberHasUnknownUtilityType() {
        val pack =
            RemoteModelCatalogMapper.mapPack(
                RemoteModelPackDto(
                    packId = "pack-1",
                    displayName = "Pack",
                    slot = "image_generation",
                    members =
                        listOf(
                            RemoteModelPackMemberDto(
                                role = "retired_member",
                                fileName = "retired.zip",
                                utilityType = "bogus",
                            ),
                            RemoteModelPackMemberDto(
                                role = "text_encoder",
                                fileName = "pack.zip",
                                utilityType = "onnx_model",
                            ),
                        ),
                ),
            )

        assertEquals(null, pack)
    }

    @Test
    fun mapConfiguration_rejectsUnknownModelTypeWireValue() {
        assertThrows(IllegalArgumentException::class.java) {
            RemoteModelCatalogMapper.mapConfiguration(
                RemoteModelConfigurationDto(
                    configId = "config-main-1",
                    displayName = "Test Model",
                    systemPrompt = "Hi",
                    temperature = 0.7,
                    topK = 40,
                    topP = 0.95,
                    repetitionPenalty = 1.1,
                    maxTokens = 2048,
                    contextWindow = 4096,
                    defaultAssignments = listOf("bogus"),
                ),
            )
        }
    }

    @Test
    fun mapAsset_and_mapPack_mapExplicitRequirementValues() {
        val essentialAsset =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(
                    fileName = "ggml-base.en.bin",
                    sha256 = "sha-w",
                    utilityType = "whisper",
                    requirement = "essential",
                ),
            )!!
        val optionalAsset =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(
                    fileName = "model.gguf",
                    sha256 = "sha-m",
                    requirement = "optional",
                ),
            )!!
        val optionalPack =
            RemoteModelCatalogMapper.mapPack(
                RemoteModelPackDto(
                    packId = "sd15-t2i",
                    displayName = "SD 1.5",
                    slot = "image_generation",
                    members = emptyList(),
                    requirement = "optional",
                ),
            )!!
        val essentialPack =
            RemoteModelCatalogMapper.mapPack(
                RemoteModelPackDto(
                    packId = "utility-pack",
                    displayName = "Utility",
                    slot = "image_generation",
                    members = emptyList(),
                    requirement = "essential",
                ),
            )!!

        assertEquals(CatalogAssetRequirement.ESSENTIAL, essentialAsset.requirement)
        assertEquals(CatalogAssetRequirement.OPTIONAL, optionalAsset.requirement)
        assertEquals(CatalogAssetRequirement.OPTIONAL, optionalPack.requirement)
        assertEquals(CatalogAssetRequirement.ESSENTIAL, essentialPack.requirement)
    }

    @Test
    fun mapAsset_and_mapPack_deriveFallbackRequirementWhenAbsent() {
        val whisperAsset =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "ggml-base.en.bin", sha256 = "w", utilityType = "whisper"),
            )!!
        val embeddingAsset =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "model.onnx", sha256 = "e", utilityType = "onnx_model"),
            )!!
        val titleAsset =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "model_q4.onnx", sha256 = "t", utilityType = "title_generator_encoder"),
            )!!
        val sd15PackUtility =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "sd15.zip", sha256 = "s1", utilityType = "sd15_qnn_pack"),
            )!!
        val sdxlPackUtility =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "sdxl.zip", sha256 = "s2", utilityType = "sdxl_qnn_pack"),
            )!!
        val juggernautPackUtility =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "jug.zip", sha256 = "s3", utilityType = "juggernaut_xl_qnn_pack"),
            )!!
        val chatModel =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "chat.gguf", sha256 = "c"),
            )!!
        val pack =
            RemoteModelCatalogMapper.mapPack(
                RemoteModelPackDto(
                    packId = "sdxl-t2i",
                    displayName = "SDXL",
                    slot = "image_generation",
                    members = emptyList(),
                ),
            )!!

        assertEquals(CatalogAssetRequirement.ESSENTIAL, whisperAsset.requirement)
        assertEquals(CatalogAssetRequirement.ESSENTIAL, embeddingAsset.requirement)
        assertEquals(CatalogAssetRequirement.ESSENTIAL, titleAsset.requirement)
        assertEquals(CatalogAssetRequirement.OPTIONAL, sd15PackUtility.requirement)
        assertEquals(CatalogAssetRequirement.OPTIONAL, sdxlPackUtility.requirement)
        assertEquals(CatalogAssetRequirement.OPTIONAL, juggernautPackUtility.requirement)
        assertEquals(CatalogAssetRequirement.OPTIONAL, chatModel.requirement)
        assertEquals(CatalogAssetRequirement.OPTIONAL, pack.requirement)
    }

    @Test
    fun mapAsset_and_mapPack_rejectUnknownRequirementWireValues() {
        listOf("bogus", "ESSENTIAL", "").forEach { badValue ->
            assertThrows(IllegalArgumentException::class.java) {
                RemoteModelCatalogMapper.mapAsset(
                    RemoteModelAssetDto(fileName = "model.gguf", sha256 = "abc123", requirement = badValue),
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                RemoteModelCatalogMapper.mapPack(
                    RemoteModelPackDto(
                        packId = "pack-1",
                        displayName = "Pack",
                        slot = "image_generation",
                        members = emptyList(),
                        requirement = badValue,
                    ),
                )
            }
        }
    }
}
