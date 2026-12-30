package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.download.DownloadSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

/**
 * Wire DTOs for the remote model_config.json catalog.
 *
 * These mirror the previous @Serializable domain shapes field for field — same
 * keys, same defaults, and the display_name alias on the asset label — so
 * catalogs cached on disk by an earlier app version still decode identically.
 * Enum and id fields are raw wire strings (ModelType.apiValue,
 * UtilityType.apiValue, DownloadSource.sourceName, ModelFileFormat.apiValue, LocalModelConfigurationId.value); RemoteModelCatalogMapper converts
 * them to the plain domain models and rejects unknown values.
 * `requirement` is optional on the wire for backwards compatibility with
 * live/cached catalogs that predate ENC-857 (derived from utilityType/role
 * when absent), while unknown non-null values are rejected by the mapper.
 */
@Serializable
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
internal data class RemoteModelAssetDto(
    @JsonNames("displayName", "display_name")
    val displayName: String = "",
    val huggingFaceModelName: String = "",
    val huggingFacePath: String? = null,
    // Optional on the wire for backwards compatibility with live/cached
    // catalogs predating ENC-869; absent means default-branch resolution.
    val huggingFaceRevision: String? = null,
    val fileName: String,
    val sha256: String,
    val sizeInBytes: Long = 0L,
    val modelFileFormat: String? = null,
    val source: String = DownloadSource.HUGGING_FACE.sourceName,
    val utilityType: String? = null,
    val isMultimodal: Boolean = false,
    val mmprojFileName: String? = null,
    val mmprojSha256: String? = null,
    val mmprojSizeInBytes: Long? = null,
    val configurations: List<RemoteModelConfigurationDto> = emptyList(),
    val requirement: String? = null,
)

@Serializable
internal data class RemoteModelConfigurationDto(
    val configId: String,
    // Optional on the wire: absent/blank means the configuration has no name
    // of its own and resolves to its asset's name (see
    // RemoteModelAsset.effectiveConfigurationDisplayName in :core:domain).
    val displayName: String = "",
    val systemPrompt: String,
    val temperature: Double,
    val topK: Int,
    val topP: Double,
    val minP: Double = 0.0,
    val repetitionPenalty: Double,
    val maxTokens: Int,
    val contextWindow: Int,
    val thinkingEnabled: Boolean = false,
    val reasoningBudget: Int? = null,
    val defaultAssignments: List<String> = emptyList(),
)

@Serializable
internal data class RemoteModelPackMemberDto(
    val role: String,
    val fileName: String,
    val utilityType: String? = null,
)

@Serializable
internal data class RemoteModelPackDto(
    val packId: String,
    val displayName: String,
    val slot: String,
    val members: List<RemoteModelPackMemberDto>,
    val requirement: String? = null,
)
