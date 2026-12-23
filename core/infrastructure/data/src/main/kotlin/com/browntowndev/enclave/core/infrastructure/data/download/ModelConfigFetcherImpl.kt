package com.browntowndev.enclave.core.infrastructure.data.download

import android.content.Context
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.RemoteModelAsset
import com.browntowndev.enclave.domain.model.config.RemoteModelPack
import com.browntowndev.enclave.domain.model.config.RemoteModelPackMember
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.config.effectiveDisplayName
import com.browntowndev.enclave.domain.model.config.resolvedModelFileFormat
import com.browntowndev.enclave.domain.model.download.CatalogFileIdentity
import com.browntowndev.enclave.domain.model.download.LocalFileNameDisambiguator
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.ModelPackMember
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.download.ModelUrlProviderPort
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class RemoteConfigResponse(
    val assets: List<RemoteModelAssetDto>,
    val modelPacks: List<RemoteModelPackDto> = emptyList(),
)

@Singleton
class ModelConfigFetcherImpl
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val okHttpClient: OkHttpClient,
        private val modelUrlProvider: ModelUrlProviderPort,
        private val loggingPort: LoggingPort,
    ) : ModelConfigFetcherPort {
        companion object {
            private const val TAG = "ModelConfigFetcher"
            private const val CATALOG_CACHE_FILE_NAME = "model_config_cache.json"
            private const val LEGACY_SDXL_DIFFUSION_FILE = "realvis_xl_v5_dmd2.gguf"
            private val json =
                Json {
                    ignoreUnknownKeys = true
                    coerceInputValues = true
                }
        }

        @Volatile
        private var lastSuccessfulCatalog: ParsedModelCatalog? = null

        override suspend fun getPersistedParsedCatalog(): Result<ParsedModelCatalog> =
            withContext(Dispatchers.IO) {
                discardStaleCatalogCacheIfNeeded()
                lastSuccessfulCatalog?.let { cached ->
                    if (!isStaleCatalog(cached)) {
                        return@withContext Result.success(cached)
                    }
                    lastSuccessfulCatalog = null
                }
                loadCatalogFromDisk()?.let { catalog ->
                    lastSuccessfulCatalog = catalog
                    return@withContext Result.success(catalog)
                }
                Result.failure(IllegalStateException("No persisted model catalog available"))
            }

        override suspend fun fetchParsedCatalog(): Result<ParsedModelCatalog> =
            withContext(Dispatchers.IO) {
                discardStaleCatalogCacheIfNeeded()
                try {
                    val bodyString = fetchRemoteConfigBody()
                    val parsed = parseCatalogFromJson(bodyString)
                    lastSuccessfulCatalog = parsed.catalog
                    if (parsed.droppedCount == 0) {
                        persistCatalogJson(bodyString)
                    } else {
                        loggingPort.warning(
                            TAG,
                            "Not persisting degraded model catalog " +
                                "(${parsed.droppedCount} skipped for unknown utility_type)",
                        )
                    }
                    Result.success(parsed.catalog)
                } catch (e: Exception) {
                    loggingPort.error(TAG, "Failed to fetch model config: ${e.message}", e)
                    resolveCatalogAfterFetchFailure(e)
                }
            }

        override suspend fun fetchRemoteConfig(): Result<List<LocalModelAsset>> = fetchParsedCatalog().map { it.assets }

        private fun resolveCatalogAfterFetchFailure(cause: Exception): Result<ParsedModelCatalog> {
            lastSuccessfulCatalog?.let { cached ->
                if (!isStaleCatalog(cached)) {
                    loggingPort.warning(TAG, "Serving in-memory model catalog (${cached.packs.size} packs)")
                    return Result.success(cached)
                }
                lastSuccessfulCatalog = null
            }
            loadCatalogFromDisk()?.let { catalog ->
                lastSuccessfulCatalog = catalog
                loggingPort.warning(TAG, "Serving on-disk model catalog (${catalog.packs.size} packs)")
                return Result.success(catalog)
            }
            return Result.failure(cause)
        }

        private fun isStaleCatalogJson(bodyString: String): Boolean = bodyString.contains(LEGACY_SDXL_DIFFUSION_FILE)

        private fun isStaleCatalog(catalog: ParsedModelCatalog): Boolean =
            catalog.assets.any { asset -> asset.metadata.localFileName == LEGACY_SDXL_DIFFUSION_FILE }

        private fun discardStaleCatalogCacheIfNeeded() {
            val file = catalogCacheFile()
            if (!file.exists()) {
                return
            }
            val body =
                runCatching { file.readText() }.getOrNull()
                    ?: return
            if (!isStaleCatalogJson(body)) {
                return
            }
            loggingPort.warning(TAG, "Discarding stale model catalog cache (legacy SDXL GGUF filename)")
            file.delete()
            lastSuccessfulCatalog = null
        }

        private fun catalogCacheFile(): File = File(context.filesDir, CATALOG_CACHE_FILE_NAME)

        private fun persistCatalogJson(bodyString: String) {
            runCatching {
                catalogCacheFile().writeText(bodyString)
            }.onFailure { error ->
                loggingPort.warning(TAG, "Failed to persist model catalog cache: ${error.message}")
            }
        }

        private fun loadCatalogFromDisk(): ParsedModelCatalog? {
            val file = catalogCacheFile()
            if (!file.exists()) {
                return null
            }
            val body =
                runCatching { file.readText() }
                    .onFailure { error ->
                        loggingPort.warning(TAG, "Failed to read model catalog cache: ${error.message}")
                    }.getOrNull()
                    ?: return null
            if (isStaleCatalogJson(body)) {
                loggingPort.warning(TAG, "Discarding stale model catalog cache (legacy SDXL GGUF filename)")
                file.delete()
                return null
            }
            return runCatching {
                parseCatalogFromJson(body).catalog
            }.onFailure { error ->
                loggingPort.warning(TAG, "Failed to parse model catalog cache: ${error.message}")
            }.getOrNull()
        }

        private data class ParsedCatalogOutcome(
            val catalog: ParsedModelCatalog,
            val droppedCount: Int,
        )

        private fun parseCatalogFromJson(bodyString: String): ParsedCatalogOutcome {
            val configResponse = json.decodeFromString<RemoteConfigResponse>(bodyString)
            val skippedAssets =
                configResponse.assets.filter { dto ->
                    dto.utilityType != null && UtilityType.fromApiValue(dto.utilityType) == null
                }
            skippedAssets.forEach { dto ->
                loggingPort.warning(
                    TAG,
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
                loggingPort.warning(
                    TAG,
                    "Skipped catalog pack '${dto.packId}' with unknown-utility member(s): $droppedMembers",
                )
            }
            val remotePacks = configResponse.modelPacks.mapNotNull(RemoteModelCatalogMapper::mapPack)
            val assets = toLocalModelAssets(remoteAssets)
            val packs = buildModelPacks(remotePacks, assets)
            loggingPort.info(TAG, "Parsed ${remoteAssets.size} model assets, ${packs.size} packs")
            return ParsedCatalogOutcome(
                catalog = ParsedModelCatalog(assets = assets, packs = packs),
                droppedCount = skippedAssets.size + skippedPacks.size,
            )
        }

        private fun fetchRemoteConfigBody(): String {
            val configUrl = modelUrlProvider.getConfigUrl()
            loggingPort.info(TAG, "Fetching config from URL: $configUrl")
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

        private fun buildModelPacks(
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
        private fun resolvePackMemberAsset(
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

        private fun validatePackMember(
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

        /**
         * Converts RemoteModelAsset list to a list of LocalModelAsset.
         * Each asset naturally contains its configurations; no deduplication needed.
         */
        override fun toLocalModelAssets(assets: List<RemoteModelAsset>): List<LocalModelAsset> {
            val catalogIdentities =
                assets.map { asset ->
                    CatalogFileIdentity(
                        fileName = asset.fileName,
                        sha256 = asset.sha256,
                        huggingFacePath = asset.huggingFacePath,
                        utilityType = asset.utilityType,
                    )
                }
            return assets.map { asset ->
                toLocalModelAsset(
                    asset = asset,
                    catalogIdentities = catalogIdentities,
                )
            }
        }

        private fun toLocalModelAsset(
            asset: RemoteModelAsset,
            catalogIdentities: List<CatalogFileIdentity>,
        ): LocalModelAsset {
            loggingPort.debug(TAG, "Model Asset File: ${asset.fileName}, configs: ${asset.configurations.size}")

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

        private fun toLocalConfigurations(asset: RemoteModelAsset): List<LocalModelConfiguration> =
            asset.configurations.map { config ->
                LocalModelConfiguration(
                    id = config.configId,
                    localModelId = LocalModelId(""),
                    displayName = config.displayName,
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

        private fun validateAsset(asset: RemoteModelAsset) {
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
    }
