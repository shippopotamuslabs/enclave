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
 *
 * UtilityType is the one exception: a present-but-unknown utility_type means
 * the asset (or pack member) belongs to a retired utility type that older
 * catalogs still list, so [mapAsset] returns null and [mapPack] drops the
 * whole pack when any member is unknown, instead of failing the whole
 * catalog parse. Dropping only the member would leave a zombie pack that
 * reports complete without its required VAE/text-encoder files. This
 * mirrors the Firestore sync handler, which skips utility docs with unknown
 * utility_type rather than failing sync.
 *
 * Legacy `defaultAssignments` wire values `fast`/`thinking` (ENC-654) map
 * to [ModelType.DEFAULT]: already-deployed catalogs still declare them, and
 * `SetDefaultModelUseCase` rejects the deprecated slots, so passing them
 * through would silently seed no chat default on fresh downloads.
 */
internal object RemoteModelCatalogMapper {
    fun mapAsset(dto: RemoteModelAssetDto): RemoteModelAsset? {
        val utilityType =
            when (val resolution = resolveUtilityType(dto.utilityType)) {
                is UtilityTypeResolution.Known -> resolution.utilityType
                UtilityTypeResolution.UnknownWireValue -> return null
            }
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
            defaultAssignments = dto.defaultAssignments.map(::requireDefaultAssignmentModelType),
        )

    fun mapPack(dto: RemoteModelPackDto): RemoteModelPack? {
        val requirement =
            dto.requirement?.let(::requireRequirement)
                ?: CatalogAssetRequirement.OPTIONAL
        // Drop the whole pack when any member is skipped, never offer a
        // partially-mapped pack as complete.
        val members = dto.members.mapNotNull(::mapPackMember)
        if (members.size != dto.members.size) {
            return null
        }
        return RemoteModelPack(
            packId = dto.packId,
            displayName = dto.displayName,
            slot = requireModelType(dto.slot),
            members = members,
            requirement = requirement,
        )
    }

    fun mapPackMember(dto: RemoteModelPackMemberDto): RemoteModelPackMember? {
        val utilityType =
            when (val resolution = resolveUtilityType(dto.utilityType)) {
                is UtilityTypeResolution.Known -> resolution.utilityType
                UtilityTypeResolution.UnknownWireValue -> return null
            }
        return RemoteModelPackMember(
            role = dto.role,
            fileName = dto.fileName,
            utilityType = utilityType,
        )
    }

    /**
     * Single owner of unknown-utility skip semantics: distinguishes an absent
     * wire value (known, non-utility) from a present-but-unknown one (skip).
     */
    private sealed interface UtilityTypeResolution {
        data class Known(
            val utilityType: UtilityType?,
        ) : UtilityTypeResolution

        data object UnknownWireValue : UtilityTypeResolution
    }

    private fun resolveUtilityType(wireValue: String?): UtilityTypeResolution =
        if (wireValue == null) {
            UtilityTypeResolution.Known(null)
        } else {
            UtilityType
                .fromApiValue(wireValue)
                ?.let(UtilityTypeResolution::Known)
                ?: UtilityTypeResolution.UnknownWireValue
        }

    /**
     * `defaultAssignments` decode (ENC-654): legacy `fast`/`thinking` wire
     * values collapse to [ModelType.DEFAULT], mirroring
     * `ChatInferenceService.decodeModelTypeExtra`. Other slots keep the
     * strict [requireModelType] decode.
     */
    private fun requireDefaultAssignmentModelType(wireValue: String): ModelType =
        when (wireValue) {
            // ModelType.FAST.apiValue / ModelType.THINKING.apiValue, spelled
            // out so this path does not reference the deprecated entries.
            "fast", "thinking" -> ModelType.DEFAULT
            else -> requireModelType(wireValue)
        }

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

    private fun requireRequirement(wireValue: String): CatalogAssetRequirement =
        CatalogAssetRequirement.fromApiValue(wireValue)
            ?: throw IllegalArgumentException("Unknown CatalogAssetRequirement in model catalog: $wireValue")

    private fun requireModelFileFormat(wireValue: String): ModelFileFormat =
        ModelFileFormat.fromApiValue(wireValue)
            ?: throw IllegalArgumentException("Unknown ModelFileFormat in model catalog: $wireValue")
}
