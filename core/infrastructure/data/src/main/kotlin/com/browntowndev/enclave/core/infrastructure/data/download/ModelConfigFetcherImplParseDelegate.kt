package com.browntowndev.enclave.core.infrastructure.data.download
import com.browntowndev.enclave.application.port.download.ModelUrlProviderPort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.RemoteModelAsset
import com.browntowndev.enclave.domain.model.config.RemoteModelPack
import com.browntowndev.enclave.domain.model.config.RemoteModelPackMember
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.config.effectiveConfigurationDisplayName
import com.browntowndev.enclave.domain.model.config.effectiveDisplayName
import com.browntowndev.enclave.domain.model.config.resolvedModelFileFormat
import com.browntowndev.enclave.domain.model.download.CatalogFileIdentity
import com.browntowndev.enclave.domain.model.download.LocalFileNameDisambiguator
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.ModelPackMember
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

internal const val MODEL_CONFIG_FETCHER_TAG = "ModelConfigFetcher"

internal const val CATALOG_CACHE_FILE_NAME = "model_config_cache.json"

internal const val LEGACY_SDXL_DIFFUSION_FILE = "realvis_xl_v5_dmd2.gguf"

internal val modelConfigFetcherJson =
    Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

@Serializable
internal data class RemoteConfigResponse(
    val assets: List<RemoteModelAssetDto>,
    val modelPacks: List<RemoteModelPackDto> = emptyList(),
)

internal class ModelConfigFetcherImplParseDelegate(
    private val okHttpClient: OkHttpClient,
    private val modelUrlProvider: ModelUrlProviderPort,
    private val toLocalModelAssets: (List<RemoteModelAsset>) -> List<LocalModelAsset>,
) {
    internal data class ParsedCatalogOutcome(
        val catalog: ParsedModelCatalog,
        val droppedCount: Int,
    )

    fun parseCatalogFromJson(bodyString: String): ParsedCatalogOutcome {
        val configResponse = modelConfigFetcherJson.decodeFromString<RemoteConfigResponse>(bodyString)
        val skippedAssets =
            configResponse.assets.filter { dto ->
                dto.utilityType != null && UtilityType.fromApiValue(dto.utilityType) == null
            }
        skippedAssets.forEach { dto ->
            DebugLog.w(
                MODEL_CONFIG_FETCHER_TAG,
                "Skipped catalog asset '${dto.fileName}' with unknown utility_type '${dto.utilityType}'",
            )
        }
        val remoteAssets = configResponse.assets.mapNotNull(RemoteModelCatalogMapper::mapAsset)
        val skippedPacks =
            configResponse.modelPacks.filter { dto ->
                dto.members.any { member ->
                    member.utilityType != null && UtilityType.fromApiValue(member.utilityType) == null
                }
            }
        skippedPacks.forEach { dto ->
            val droppedMembers =
                dto.members
                    .filter { member ->
                        member.utilityType != null && UtilityType.fromApiValue(member.utilityType) == null
                    }.joinToString(", ") { member -> "'${member.fileName}'='${member.utilityType}'" }
            DebugLog.w(
                MODEL_CONFIG_FETCHER_TAG,
                "Skipped catalog pack '${dto.packId}' with unknown-utility member(s): $droppedMembers",
            )
        }
        val remotePacks = configResponse.modelPacks.mapNotNull(RemoteModelCatalogMapper::mapPack)
        val assets = toLocalModelAssets(remoteAssets)
        val packs = buildModelPacks(remotePacks, assets)
        DebugLog.i(MODEL_CONFIG_FETCHER_TAG, "Parsed ${remoteAssets.size} model assets, ${packs.size} packs")
        return ParsedCatalogOutcome(
            catalog = ParsedModelCatalog(assets = assets, packs = packs),
            droppedCount = skippedAssets.size + skippedPacks.size,
        )
    }

    fun buildModelPacks(
        remotePacks: List<RemoteModelPack>,
        assets: List<LocalModelAsset>,
    ): List<ModelPack> {
        val packIds = mutableSetOf<String>()

        return remotePacks.map { remotePack ->
            require(packIds.add(remotePack.packId)) {
                "Duplicate model pack id: ${remotePack.packId}"
            }
            val members =
                remotePack.members.map { member ->
                    val role =
                        ModelPackRole.fromApiValue(member.role)
                            ?: throw IllegalArgumentException("Unknown pack member role: ${member.role}")
                    val asset = resolvePackMemberAsset(member, role, assets)
                    validatePackMember(role, member, asset, remotePack.requirement)
                    ModelPackMember(role = role, asset = asset)
                }
            ModelPack(
                packId = remotePack.packId,
                displayName = remotePack.displayName,
                slot = remotePack.slot,
                members = members,
                requirement = remotePack.requirement,
            )
        }
    }

    /**
     * Resolves a pack member to the correct catalog asset when multiple [assets] rows share
     * the same [RemoteModelPackMember.fileName] (e.g. SDXL diffusion + utility zip).
     */
    fun resolvePackMemberAsset(
        member: RemoteModelPackMember,
        role: ModelPackRole,
        assets: List<LocalModelAsset>,
    ): LocalModelAsset {
        val candidates = assets.filter { it.metadata.localFileName == member.fileName }
        require(candidates.isNotEmpty()) {
            "Pack member file not found in assets: ${member.fileName}"
        }
        return when (role) {
            ModelPackRole.DIFFUSION ->
                candidates.firstOrNull { asset ->
                    asset.metadata.utilityType == null &&
                        asset.configurations.any { config ->
                            ModelType.IMAGE_GENERATION in config.defaultAssignments ||
                                ModelType.IMAGE_EDIT in config.defaultAssignments
                        }
                } ?: error(
                    "Diffusion pack member must reference a non-utility image asset: ${member.fileName}",
                )
            ModelPackRole.VAE,
            ModelPackRole.TEXT_ENCODER,
            -> {
                val utilityType =
                    requireNotNull(member.utilityType) {
                        "Utility pack member must declare utilityType: ${member.fileName}"
                    }
                candidates.firstOrNull { it.metadata.utilityType == utilityType }
                    ?: error(
                        "Pack member utilityType mismatch for ${member.fileName}: expected $utilityType",
                    )
            }
        }
    }

    fun validatePackMember(
        role: ModelPackRole,
        member: RemoteModelPackMember,
        asset: LocalModelAsset,
        packRequirement: CatalogAssetRequirement,
    ) {
        require(asset.metadata.requirement == packRequirement) {
            "Pack (${packRequirement.apiValue}) member ${member.fileName} " +
                "has mismatched requirement: ${asset.metadata.requirement.apiValue}"
        }
        when (role) {
            ModelPackRole.DIFFUSION -> {
                require(member.utilityType == null) {
                    "Diffusion pack member must not declare utilityType: ${member.fileName}"
                }
                require(asset.metadata.utilityType == null) {
                    "Diffusion pack member must reference a non-utility asset: ${member.fileName}"
                }
                require(
                    asset.configurations.any { config ->
                        ModelType.IMAGE_GENERATION in config.defaultAssignments ||
                            ModelType.IMAGE_EDIT in config.defaultAssignments
                    },
                ) {
                    "Diffusion pack member must default-assign image_generation or image_edit: ${member.fileName}"
                }
            }
            ModelPackRole.VAE,
            ModelPackRole.TEXT_ENCODER,
            -> {
                val utilityType =
                    member.utilityType
                        ?: throw IllegalArgumentException(
                            "Utility pack member must declare utilityType: ${member.fileName}",
                        )
                require(asset.metadata.utilityType == utilityType) {
                    "Pack member utilityType mismatch for ${member.fileName}: " +
                        "expected $utilityType, found ${asset.metadata.utilityType}"
                }
            }
        }
    }

    fun toLocalModelAsset(
        asset: RemoteModelAsset,
        catalogIdentities: List<CatalogFileIdentity>,
    ): LocalModelAsset {
        DebugLog.d(MODEL_CONFIG_FETCHER_TAG, "Model Asset File: ${asset.fileName}, configs: ${asset.configurations.size}")

        validateAsset(asset)

        val assetDisplayName = asset.effectiveDisplayName()
        val localFileName =
            LocalFileNameDisambiguator.resolveLocalFileName(
                identity =
                    CatalogFileIdentity(
                        fileName = asset.fileName,
                        sha256 = asset.sha256,
                        huggingFacePath = asset.huggingFacePath,
                        utilityType = asset.utilityType,
                    ),
                catalog = catalogIdentities,
            )

        val metadata =
            LocalModelMetadata(
                id = LocalModelId(""),
                displayName = assetDisplayName,
                huggingFaceModelName = asset.huggingFaceModelName,
                huggingFacePath = asset.huggingFacePath,
                huggingFaceRevision = asset.huggingFaceRevision,
                remoteFileName = asset.fileName,
                localFileName = localFileName,
                sha256 = asset.sha256,
                sizeInBytes = asset.sizeInBytes,
                modelFileFormat = asset.resolvedModelFileFormat(),
                source = asset.source,
                utilityType = asset.utilityType,
                isMultimodal = asset.isMultimodal,
                mmprojRemoteFileName = asset.mmprojFileName,
                mmprojLocalFileName = asset.mmprojFileName,
                mmprojSha256 = asset.mmprojSha256,
                mmprojSizeInBytes = asset.mmprojSizeInBytes,
                requirement = asset.requirement,
            )

        val configurations = toLocalConfigurations(asset)

        return LocalModelAsset(
            metadata = metadata,
            configurations = configurations,
        )
    }

    fun toLocalConfigurations(asset: RemoteModelAsset): List<LocalModelConfiguration> =
        asset.configurations.map { config ->
            LocalModelConfiguration(
                id = config.configId,
                localModelId = LocalModelId(""),
                displayName = asset.effectiveConfigurationDisplayName(config),
                maxTokens = config.maxTokens,
                contextWindow = config.contextWindow,
                temperature = config.temperature,
                topP = config.topP,
                topK = config.topK,
                minP = config.minP,
                repetitionPenalty = config.repetitionPenalty,
                thinkingEnabled = config.thinkingEnabled,
                reasoningBudget =
                    config.reasoningBudget
                        ?: LocalModelConfiguration.defaultReasoningBudget(config.contextWindow),
                systemPrompt = config.systemPrompt,
                isSystemPreset = true,
                defaultAssignments = config.defaultAssignments,
            )
        }

    fun validateAsset(asset: RemoteModelAsset) {
        if (asset.utilityType != null) {
            require(asset.configurations.isEmpty()) {
                "Utility asset ${asset.fileName} must not declare LLM configurations."
            }
            return
        }

        require(asset.configurations.isNotEmpty()) {
            "Non-utility asset ${asset.fileName} must declare at least one configuration."
        }
        require(asset.effectiveDisplayName().isNotBlank()) {
            "Non-utility asset ${asset.fileName} must declare displayName."
        }
    }

    fun fetchRemoteConfigBody(): String {
        val configUrl = modelUrlProvider.getConfigUrl()
        DebugLog.i(MODEL_CONFIG_FETCHER_TAG, "Fetching config from URL: $configUrl")
        val request =
            Request
                .Builder()
                .url(configUrl)
                .header("Cache-Control", "no-cache")
                .build()

        return okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw Exception("HTTP ${response.code}: ${response.message}")
            }
            response.body?.string() ?: throw Exception("Empty response body")
        }
    }
}
