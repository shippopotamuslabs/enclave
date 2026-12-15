package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.RemoteModelAsset
import com.browntowndev.enclave.domain.model.config.RemoteModelConfiguration
import com.browntowndev.enclave.domain.model.config.RemoteModelPack
import com.browntowndev.enclave.domain.model.config.RemoteModelPackMember
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Maps catalog DTOs to the plain domain models.
 *
 * Missing fields never reach this mapper: the DTO defaults mirror the former
 * domain defaults (including the HUGGING_FACE source), and a null
 * modelFileFormat stays null so resolvedModelFileFormat() can fall back to the
 * file-name extension. Present-but-unknown enum wire values throw instead of
 * taking the lenient companion defaults (ModelType -> MAIN,
 * DownloadSource -> HUGGING_FACE), matching the previous @Serializable enum
 * decoding, which failed the whole parse so the fetcher served its cache.
 */
internal object RemoteModelCatalogMapper {
    fun mapAsset(dto: RemoteModelAssetDto): RemoteModelAsset {
        val utilityType = dto.utilityType?.let(::requireUtilityType)
        val requirement =
            dto.requirement?.let(::requireRequirement)
                ?: CatalogAssetRequirement.defaultForAsset(utilityType)
        return RemoteModelAsset(
            displayName = dto.displayName,
            huggingFaceModelName = dto.huggingFaceModelName,
            huggingFacePath = dto.huggingFacePath,
            huggingFaceRevision = dto.huggingFaceRevision?.trim()?.takeIf { it.isNotEmpty() },
            fileName = dto.fileName,
            sha256 = dto.sha256,
            sizeInBytes = dto.sizeInBytes,
            modelFileFormat = dto.modelFileFormat?.let(::requireModelFileFormat),
            source = requireDownloadSource(dto.source),
            utilityType = utilityType,
            isMultimodal = dto.isMultimodal,
            mmprojFileName = dto.mmprojFileName,
            mmprojSha256 = dto.mmprojSha256,
            mmprojSizeInBytes = dto.mmprojSizeInBytes,
            configurations = dto.configurations.map(::mapConfiguration),
            requirement = requirement,
        )
    }

    fun mapConfiguration(dto: RemoteModelConfigurationDto): RemoteModelConfiguration =
        RemoteModelConfiguration(
            configId = LocalModelConfigurationId(dto.configId),
            displayName = dto.displayName,
            systemPrompt = dto.systemPrompt,
            temperature = dto.temperature,
            topK = dto.topK,
            topP = dto.topP,
            minP = dto.minP,
            repetitionPenalty = dto.repetitionPenalty,
            maxTokens = dto.maxTokens,
            contextWindow = dto.contextWindow,
            thinkingEnabled = dto.thinkingEnabled,
            reasoningBudget = dto.reasoningBudget,
            defaultAssignments = dto.defaultAssignments.map(::requireModelType),
        )

    fun mapPack(dto: RemoteModelPackDto): RemoteModelPack {
        val requirement =
            dto.requirement?.let(::requireRequirement)
                ?: CatalogAssetRequirement.OPTIONAL
        return RemoteModelPack(
            packId = dto.packId,
            displayName = dto.displayName,
            slot = requireModelType(dto.slot),
            members = dto.members.map(::mapPackMember),
            requirement = requirement,
        )
    }

    fun mapPackMember(dto: RemoteModelPackMemberDto): RemoteModelPackMember =
        RemoteModelPackMember(
            role = dto.role,
            fileName = dto.fileName,
            utilityType = dto.utilityType?.let(::requireUtilityType),
        )

    private fun requireModelType(wireValue: String): ModelType {
        require(ModelType.entries.any { it.apiValue == wireValue }) {
            "Unknown ModelType in model catalog: $wireValue"
        }
        return ModelType.fromApiValue(wireValue)
    }

    private fun requireDownloadSource(wireValue: String): DownloadSource {
        require(DownloadSource.entries.any { it.sourceName == wireValue }) {
            "Unknown DownloadSource in model catalog: $wireValue"
        }
        return DownloadSource.fromSourceName(wireValue)
    }

    private fun requireUtilityType(wireValue: String): UtilityType {
        require(UtilityType.entries.any { it.apiValue == wireValue }) {
            "Unknown UtilityType in model catalog: $wireValue"
        }
        return checkNotNull(UtilityType.fromApiValue(wireValue)) {
            "Unknown UtilityType in model catalog: $wireValue"
        }
    }

    private fun requireRequirement(wireValue: String): CatalogAssetRequirement =
        CatalogAssetRequirement.fromApiValue(wireValue)
            ?: throw IllegalArgumentException("Unknown CatalogAssetRequirement in model catalog: $wireValue")

    private fun requireModelFileFormat(wireValue: String): ModelFileFormat =
        when (wireValue) {
            ModelFileFormat.LITERTLM.name -> ModelFileFormat.LITERTLM
            "LITERT" -> ModelFileFormat.LITERT_ALIAS
            ModelFileFormat.GGUF.name -> ModelFileFormat.GGUF
            "BIN" -> ModelFileFormat.BIN
            "ONNX" -> ModelFileFormat.ONNX
            "SAFETENSORS" -> ModelFileFormat.SAFETENSORS
            "TXT" -> ModelFileFormat.TXT
            else -> throw IllegalArgumentException("Unknown ModelFileFormat in model catalog: $wireValue")
        }
}
