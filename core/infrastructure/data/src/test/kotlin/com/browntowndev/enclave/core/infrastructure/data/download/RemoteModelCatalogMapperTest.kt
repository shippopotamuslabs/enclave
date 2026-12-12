package com.browntowndev.enclave.core.infrastructure.data.download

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

        val asset = RemoteModelCatalogMapper.mapAsset(dto)

        assertEquals(ModelFileFormat.LITERT_ALIAS, asset.modelFileFormat)
        assertEquals(DownloadSource.HUGGING_FACE_PROXY, asset.source)
        assertEquals(UtilityType.WHISPER, asset.utilityType)
        val config = asset.configurations.single()
        assertEquals(LocalModelConfigurationId("config-main-1"), config.configId)
        assertEquals(listOf(ModelType.MAIN, ModelType.FAST), config.defaultAssignments)
    }

    @Test
    fun mapAsset_preservesNullFormatAndUtilityType() {
        val asset =
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "model.gguf", sha256 = "abc123"),
            )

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
            )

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
        assertThrows(IllegalArgumentException::class.java) {
            RemoteModelCatalogMapper.mapAsset(
                RemoteModelAssetDto(fileName = "model.gguf", sha256 = "abc123", utilityType = "bogus"),
            )
        }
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
}
