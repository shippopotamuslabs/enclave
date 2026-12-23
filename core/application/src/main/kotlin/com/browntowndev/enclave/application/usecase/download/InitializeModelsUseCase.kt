package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.usecase.modelconfig.SyncLocalModelRegistryUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncUtilityModelRegistryUseCase
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.LocalImagePackDownloadPolicy
import com.browntowndev.enclave.domain.model.download.LocalImagePackMemberFilter
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities
import com.browntowndev.enclave.domain.model.download.filterForDownload
import com.browntowndev.enclave.domain.model.download.resolveOptionalPackId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.download.QnnPackInstallerPort
import com.browntowndev.enclave.application.port.media.GpuCapabilityPort
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Use case for initializing models at app startup.
 * Fetches remote config, registers expected models in registry, and checks which models need to be downloaded.
 */
open class InitializeModelsUseCase
    @Inject
    constructor(
        private val modelConfigFetcher: ModelConfigFetcherPort,
        private val activeModelProvider: ActiveModelProviderPort,
        private val syncLocalModelRegistryUseCase: SyncLocalModelRegistryUseCase,
        private val localModelRepository: com.browntowndev.enclave.application.port.repository.LocalModelPort,
        private val modelDownloadOrchestrator: ModelDownloadOrchestratorPort,
        private val checkModelsUseCase: CheckModelsUseCase,
        private val syncUtilityModelRegistryUseCase: SyncUtilityModelRegistryUseCase,
        private val gpuCapabilityPort: GpuCapabilityPort,
        private val capabilityPort: LocalImageGenerationCapabilityPort,
        private val resolveSd15QnnPackCatalogAssetUseCase: ResolveSd15QnnPackCatalogAssetUseCase,
        private val qnnPackInstaller: QnnPackInstallerPort,
        private val optionalPackDecisionPort: OptionalPackDecisionPort,
        private val ioDispatcher: CoroutineDispatcher,
    ) {
        /**
         * Executes the model initialization logic.
         * @return DownloadModelsResult containing which models need to be downloaded
         */
        open suspend operator fun invoke(): DownloadModelsResult =
            withContext(ioDispatcher) {
                checkModelsResult()
            }

        private suspend fun resolveDeclinedAssetShas(
            catalog: ParsedModelCatalog,
            candidateAssets: List<LocalModelAsset>,
        ): Set<String> {
            val declinedPackIds =
                optionalPackDecisionPort
                    .getDecisions()
                    .filterValues { it == OptionalPackDecision.DECLINED }
                    .keys
            if (declinedPackIds.isEmpty()) {
                return emptySet()
            }
            return buildSet {
                for (pack in catalog.packs) {
                    if (pack.packId in declinedPackIds) {
                        pack.members
                            .filterNot { it.asset.metadata.requirement.isEssential }
                            .forEach { add(it.asset.metadata.sha256) }
                    }
                }
                for (asset in candidateAssets) {
                    val packId = resolveOptionalPackId(asset, catalog)
                    if (packId != null && packId in declinedPackIds) {
                        add(asset.metadata.sha256)
                    }
                }
            }
        }

        /**
         * Returns the full DownloadModelsResult including scan result and models to download.
         * This allows passing scan results downstream to avoid duplicate scanning.
         */
        private suspend fun checkModelsResult(): DownloadModelsResult {
            val localImageGenerationSupported = gpuCapabilityPort.isLocalImageGenerationSupported()
            val mainIsApi =
                activeModelProvider.getActiveConfiguration(ModelType.MAIN)?.isLocal == false

            val catalogResolution = resolveCatalogWithFallback(localImageGenerationSupported)
            catalogResolution.earlyResult?.let { return it }
            val catalog = checkNotNull(catalogResolution.catalog)

            val remoteAssets = catalog.assets

            // QNN pack zips are NOT hashed/extracted here. This use case runs inside the vault
            // unlock coroutine, so it must stay cheap (stat-level checks only). A pack whose zip
            // is on disk but not yet extracted scans as missing, flows into modelsToDownload, and
            // DownloadFinalizeWorker performs the hash + extraction with visible progress.
            val slotPlan =
                planDownloadSlots(
                    catalog = catalog,
                    localImageGenerationSupported = localImageGenerationSupported,
                    mainIsApi = mainIsApi,
                )

            val filteredAssets =
                filterDownloadAssets(
                    catalog = catalog,
                    slotPlan = slotPlan,
                    mainIsApi = mainIsApi,
                    remoteAssets = remoteAssets,
                )

            val tierAwareAssets =
                applyTierAwareDownloadFilter(
                    catalog = catalog,
                    slotPlan = slotPlan,
                    filteredAssets = filteredAssets,
                    capabilities = capabilityPort.getCapabilities(),
                )

            return completeCheckModelsResult(
                slotPlan = slotPlan,
                filteredAssets = filteredAssets,
                tierAwareAssets = tierAwareAssets,
                remoteAssets = remoteAssets,
            )
        }

        private suspend fun resolveCatalogWithFallback(localImageGenerationSupported: Boolean): CatalogResolution {
            val catalogResult = modelConfigFetcher.fetchParsedCatalog()
            var earlyResult: DownloadModelsResult? = null
            val catalog =
                catalogResult.getOrElse {
                    val currentModels = currentLocalModels()

                    if (currentModels.isEmpty()) throw it

                    earlyResult =
                        handleCatalogFetchFailure(
                            currentModels = currentModels,
                            localImageGenerationSupported = localImageGenerationSupported,
                        )
                    null
                }
            return CatalogResolution(catalog = catalog, earlyResult = earlyResult)
        }

        private suspend fun planDownloadSlots(
            catalog: ParsedModelCatalog,
            localImageGenerationSupported: Boolean,
            mainIsApi: Boolean,
        ): DownloadSlotPlan {
            val suppressImageGenerationSlot =
                isImageSlotSuppressed(
                    ModelType.IMAGE_GENERATION,
                    localImageGenerationSupported,
                    mainIsApi,
                )
            val suppressImageEditSlot =
                isImageSlotSuppressed(
                    ModelType.IMAGE_EDIT,
                    localImageGenerationSupported,
                    mainIsApi,
                )
            val downloadSlice =
                filterForDownload(
                    catalog,
                    suppressImageGenerationSlot = suppressImageGenerationSlot,
                    suppressImageEditSlot = suppressImageEditSlot,
                )
            val utilityAssets =
                augmentSd15QnnPackUtilities(
                    utilities = downloadSlice.utilityAssets,
                    suppressImageGenerationDownloads = suppressImageGenerationSlot,
                    hasLocalImageGenerationSlot = ModelType.IMAGE_GENERATION in downloadSlice.slotAssignments,
                )
            return DownloadSlotPlan(
                suppressImageGenerationSlot = suppressImageGenerationSlot,
                suppressImageEditSlot = suppressImageEditSlot,
                slotAssignments = downloadSlice.slotAssignments,
                utilityAssets = utilityAssets,
                packMemberAssets = downloadSlice.packMemberAssets,
            )
        }

        private suspend fun filterDownloadAssets(
            catalog: ParsedModelCatalog,
            slotPlan: DownloadSlotPlan,
            mainIsApi: Boolean,
            remoteAssets: List<LocalModelAsset>,
        ): FilteredDownloadAssets {
            val softDeletedAssets = localModelRepository.getSoftDeletedModels()

            val softDeletedShaSet = softDeletedAssets.mapTo(mutableSetOf()) { it.metadata.sha256 }
            val declinedAssetShas =
                resolveDeclinedAssetShas(
                    catalog = catalog,
                    candidateAssets = slotPlan.slotAssignments.values + slotPlan.utilityAssets + remoteAssets + slotPlan.packMemberAssets,
                )
            val excludedShaSet = softDeletedShaSet + declinedAssetShas
            val imageGenPackMemberShas = catalog.packMemberSha256sForSlot(ModelType.IMAGE_GENERATION)
            val imageEditPackMemberShas = catalog.packMemberSha256sForSlot(ModelType.IMAGE_EDIT)
            val filteredSlotAssignments =
                filterSlotAssignments(
                    slotAssignments = slotPlan.slotAssignments,
                    excludedShaSet = excludedShaSet,
                    mainIsApi = mainIsApi,
                )
            val filteredUtilityAssets =
                filterUtilityAssets(
                    utilityAssets = slotPlan.utilityAssets,
                    excludedShaSet = excludedShaSet,
                    suppressImageGenerationSlot = slotPlan.suppressImageGenerationSlot,
                    suppressImageEditSlot = slotPlan.suppressImageEditSlot,
                    remoteAssets = remoteAssets,
                    imageGenPackMemberShas = imageGenPackMemberShas,
                    imageEditPackMemberShas = imageEditPackMemberShas,
                )
            return FilteredDownloadAssets(
                filteredSlotAssignments = filteredSlotAssignments,
                filteredUtilityAssets = filteredUtilityAssets,
                imageGenPackMemberShas = imageGenPackMemberShas,
                imageEditPackMemberShas = imageEditPackMemberShas,
                excludedShaSet = excludedShaSet,
                softDeletedAssets = softDeletedAssets,
            )
        }

        private suspend fun completeCheckModelsResult(
            slotPlan: DownloadSlotPlan,
            filteredAssets: FilteredDownloadAssets,
            tierAwareAssets: TierAwareDownloadAssets,
            remoteAssets: List<LocalModelAsset>,
        ): DownloadModelsResult {
            val modelsResult =
                checkModelsUseCase(
                    expectedModels = tierAwareAssets.tierAwareSlotAssignments,
                    utilityAssets = tierAwareAssets.tierAwareUtilityAssets + tierAwareAssets.tierAwarePackMemberAssets,
                )

            if (modelsResult.scanResult.directoryError) {
                return finalizeStartupResult(
                    result = modelsResult,
                    suppressImageGenerationSlot = slotPlan.suppressImageGenerationSlot,
                    suppressImageEditSlot = slotPlan.suppressImageEditSlot,
                )
            }

            val availableSoftDeleted =
                availableSoftDeletedAssets(
                    softDeletedAssets = filteredAssets.softDeletedAssets,
                    remoteAssets = remoteAssets,
                )
            val availableToRedownload =
                (modelsResult.availableToRedownload + availableSoftDeleted)
                    .distinctBy { it.metadata.sha256 }

            val modelsToDownloadShaSet = modelsResult.modelsToDownload.mapTo(mutableSetOf()) { it.metadata.sha256 }

            syncAvailableAssets(
                modelsToDownloadShaSet = modelsToDownloadShaSet,
                tierAwareSlotAssignments = tierAwareAssets.tierAwareSlotAssignments,
                tierAwareUtilityAssets = tierAwareAssets.tierAwareUtilityAssets,
                tierAwarePackMemberAssets = tierAwareAssets.tierAwarePackMemberAssets,
            )

            val startupResultWithAvailableModels =
                modelsResult.copy(
                    availableToRedownload = availableToRedownload,
                    imageGenerationPackMemberSha256s = filteredAssets.imageGenPackMemberShas,
                    imageEditPackMemberSha256s = filteredAssets.imageEditPackMemberShas,
                )
            return finalizeStartupResult(
                result = startupResultWithAvailableModels,
                suppressImageGenerationSlot = slotPlan.suppressImageGenerationSlot,
                suppressImageEditSlot = slotPlan.suppressImageEditSlot,
            )
        }

        /** Currently assigned local models by slot, for the catalog-fetch failure fallback. */
        private suspend fun currentLocalModels(): Map<ModelType, LocalModelAsset> =
            ModelType.entries
                .associateWith { modelType ->
                    val config = activeModelProvider.getActiveConfiguration(modelType)
                    if (config != null && config.isLocal) {
                        localModelRepository.getAssetByConfigId(config.id as LocalModelConfigurationId)
                    } else {
                        null
                    }
                }.filterValues { it != null }
                .mapValues { (_, value) ->
                    requireNotNull(value) { "Filtered model asset must be non-null" }
                }

        /**
         * Slot assignments surviving exclusion, API-assigned slots, and the unassigned-VISION
         * suppression (VISION is an API slot in onboarding but never gets a persisted API
         * assignment, so an unassigned VISION under an API MAIN must be suppressed here or a
         * later refresh resurrects the local vision download; an explicit local VISION
         * assignment always wins).
         */
        private suspend fun filterSlotAssignments(
            slotAssignments: Map<ModelType, LocalModelAsset>,
            excludedShaSet: Set<String>,
            mainIsApi: Boolean,
        ): Map<ModelType, LocalModelAsset> =
            buildMap<ModelType, LocalModelAsset> {
                for ((modelType, asset) in slotAssignments) {
                    val isExcluded = asset.metadata.sha256 in excludedShaSet
                    val activeConfig = activeModelProvider.getActiveConfiguration(modelType)
                    val isApi = activeConfig?.isLocal == false
                    val suppressUnassignedVision =
                        modelType == ModelType.VISION && mainIsApi && activeConfig == null
                    if (!isExcluded && !isApi && !suppressUnassignedVision) {
                        put(modelType, asset)
                    }
                }
            }

        /** Whether a utility asset is suppressed by an image-slot suppression flag or exclusion. */
        private fun isUtilitySuppressed(
            asset: LocalModelAsset,
            excludedShaSet: Set<String>,
            suppressImageGenerationSlot: Boolean,
            suppressImageEditSlot: Boolean,
        ): Boolean {
            val suppressedSd15 =
                suppressImageGenerationSlot &&
                    asset.metadata.utilityType == UtilityType.SD15_QNN_PACK
            val suppressedSdxl =
                suppressImageGenerationSlot &&
                    asset.metadata.utilityType == UtilityType.SDXL_QNN_PACK
            val suppressedJuggernaut =
                suppressImageEditSlot &&
                    asset.metadata.utilityType == UtilityType.JUGGERNAUT_XL_QNN_PACK
            return suppressedSd15 ||
                suppressedSdxl ||
                suppressedJuggernaut ||
                asset.metadata.sha256 in excludedShaSet
        }

        /**
         * Utility assets for download: catalog utilities surviving suppression/exclusion,
         * plus pack-member utilities of unsuppressed image packs, variant-substituted
         * (on CPU-routed tiers the SD15 catalog row resolves to the MNN zip, and queueing
         * the raw catalog QNN row alongside it would download both zips).
         */
        private fun filterUtilityAssets(
            utilityAssets: List<LocalModelAsset>,
            excludedShaSet: Set<String>,
            suppressImageGenerationSlot: Boolean,
            suppressImageEditSlot: Boolean,
            remoteAssets: List<LocalModelAsset>,
            imageGenPackMemberShas: Set<String>,
            imageEditPackMemberShas: Set<String>,
        ): List<LocalModelAsset> =
            buildList {
                addAll(
                    utilityAssets.filter { asset ->
                        !isUtilitySuppressed(
                            asset = asset,
                            excludedShaSet = excludedShaSet,
                            suppressImageGenerationSlot = suppressImageGenerationSlot,
                            suppressImageEditSlot = suppressImageEditSlot,
                        )
                    },
                )
                if (!suppressImageGenerationSlot) {
                    addAll(
                        packUtilityAssets(
                            remoteAssets = remoteAssets,
                            excludedShaSet = excludedShaSet,
                            packMemberShas = imageGenPackMemberShas,
                        ),
                    )
                }
                if (!suppressImageEditSlot) {
                    addAll(
                        packUtilityAssets(
                            remoteAssets = remoteAssets,
                            excludedShaSet = excludedShaSet,
                            packMemberShas = imageEditPackMemberShas,
                        ),
                    )
                }
            }.distinctBy { it.metadata.sha256 }

        /** Pack-member utilities of one image pack, variant-substituted and exclusion-filtered. */
        private fun packUtilityAssets(
            remoteAssets: List<LocalModelAsset>,
            excludedShaSet: Set<String>,
            packMemberShas: Set<String>,
        ): List<LocalModelAsset> =
            remoteAssets
                .filter { asset ->
                    asset.metadata.utilityType != null && asset.metadata.sha256 in packMemberShas
                }.filter { it.metadata.sha256 !in excludedShaSet }
                .map(resolveSd15QnnPackCatalogAssetUseCase::invoke)
                .filter { asset ->
                    asset.metadata.sha256 !in excludedShaSet
                }

        /** Soft-deleted assets still present in the remote catalog, with refreshed sources. */
        private fun availableSoftDeletedAssets(
            softDeletedAssets: List<LocalModelAsset>,
            remoteAssets: List<LocalModelAsset>,
        ): List<LocalModelAsset> {
            val remoteShaMap = remoteAssets.associateBy { it.metadata.sha256 }
            return softDeletedAssets
                .filter { it.metadata.sha256 in remoteShaMap.keys }
                .map { asset ->
                    val remoteAsset =
                        requireNotNull(remoteShaMap[asset.metadata.sha256]) {
                            "Soft-deleted asset ${asset.metadata.sha256} is missing from the remote map"
                        }
                    asset.copy(
                        metadata =
                            asset.metadata.copy(
                                source = remoteAsset.metadata.source,
                            ),
                    )
                }
        }

        /** Syncs already-downloaded slot, utility, and pack-member assets into the registry. */
        private suspend fun syncAvailableAssets(
            modelsToDownloadShaSet: Set<String>,
            tierAwareSlotAssignments: Map<ModelType, LocalModelAsset>,
            tierAwareUtilityAssets: List<LocalModelAsset>,
            tierAwarePackMemberAssets: List<LocalModelAsset>,
        ) {
            tierAwareSlotAssignments.forEach { (modelType, remoteAsset) ->
                if (remoteAsset.metadata.sha256 !in modelsToDownloadShaSet) {
                    syncLocalModelRegistryUseCase(modelType, remoteAsset)
                }
            }

            tierAwareUtilityAssets.forEach { utilityAsset ->
                if (utilityAsset.metadata.sha256 !in modelsToDownloadShaSet) {
                    persistUtilityAsset(utilityAsset)
                }
            }

            tierAwarePackMemberAssets.forEach { packMemberAsset ->
                if (packMemberAsset.metadata.sha256 !in modelsToDownloadShaSet) {
                    syncPackMemberAsset(packMemberAsset)
                }
            }
        }

        /** Syncs one pack-member asset under each of its slots without assigning defaults. */
        private suspend fun syncPackMemberAsset(asset: LocalModelAsset) {
            asset.configurations
                .flatMap { it.defaultAssignments }
                .distinct()
                .forEach { modelType ->
                    syncLocalModelRegistryUseCase(modelType, asset, assignAsDefault = false)
                }
        }

        private suspend fun persistUtilityAsset(asset: LocalModelAsset) {
            when (asset.metadata.utilityType) {
                UtilityType.SD15_QNN_PACK,
                UtilityType.SDXL_QNN_PACK,
                UtilityType.JUGGERNAUT_XL_QNN_PACK,
                -> {
                    val installed = qnnPackInstaller.installIfNeeded(asset.metadata)
                    if (!installed) {
                        return
                    }
                }
                else -> Unit
            }
            syncUtilityModelRegistryUseCase(asset)
        }

        /**
         * Whether local downloads for an image slot must be suppressed. Besides an
         * explicit API assignment for the slot itself, an unassigned image slot is
         * suppressed when MAIN is API: API onboarding assigns only text slots
         * (BulkAssignApiProviderUseCase), so image slots stay unassigned when the
         * user skips media setup, and without this a later run (e.g. the download
         * screen's refresh) would resurrect local image pack downloads. An explicit
         * local image assignment always wins over the MAIN-API signal.
         */
        private suspend fun isImageSlotSuppressed(
            slot: ModelType,
            localImageGenerationSupported: Boolean,
            mainIsApi: Boolean,
        ): Boolean {
            val slotConfiguration = activeModelProvider.getActiveConfiguration(slot)
            if (slotConfiguration?.isLocal == false || !localImageGenerationSupported) {
                return true
            }
            return slotConfiguration == null && mainIsApi
        }

        private suspend fun handleCatalogFetchFailure(
            currentModels: Map<ModelType, LocalModelAsset>,
            localImageGenerationSupported: Boolean,
        ): DownloadModelsResult {
            val mainIsApi =
                activeModelProvider.getActiveConfiguration(ModelType.MAIN)?.isLocal == false
            val suppressImageGenerationSlot =
                isImageSlotSuppressed(
                    ModelType.IMAGE_GENERATION,
                    localImageGenerationSupported,
                    mainIsApi,
                )
            val suppressImageEditSlot =
                isImageSlotSuppressed(
                    ModelType.IMAGE_EDIT,
                    localImageGenerationSupported,
                    mainIsApi,
                )
            val registryAssets = localModelRepository.getAllLocalAssets()
            val fallbackImageGenShas =
                LocalImagePackMemberFilter.sha256sFromAssets(
                    currentModels[ModelType.IMAGE_GENERATION]?.let { listOf(it) }.orEmpty() +
                        registryAssets.filter { asset ->
                            asset.configurations.any { ModelType.IMAGE_GENERATION in it.defaultAssignments }
                        },
                )
            val fallbackImageEditShas =
                LocalImagePackMemberFilter.sha256sFromAssets(
                    currentModels[ModelType.IMAGE_EDIT]?.let { listOf(it) }.orEmpty() +
                        registryAssets.filter { asset ->
                            asset.configurations.any { ModelType.IMAGE_EDIT in it.defaultAssignments }
                        },
                )
            val modelsResult =
                checkModelsUseCase(expectedModels = currentModels).copy(
                    imageGenerationPackMemberSha256s = fallbackImageGenShas,
                    imageEditPackMemberSha256s = fallbackImageEditShas,
                )
            return finalizeStartupResult(
                result = modelsResult,
                suppressImageGenerationSlot = suppressImageGenerationSlot,
                suppressImageEditSlot = suppressImageEditSlot,
            )
        }

        private fun finalizeStartupResult(
        result: DownloadModelsResult,
        suppressImageGenerationSlot: Boolean,
        suppressImageEditSlot: Boolean,
    ): DownloadModelsResult {
        val startupResult =
            LocalImagePackDownloadPolicy.applyStartupDownloadPolicy(
                result = result,
                suppressImageGenerationSlot = suppressImageGenerationSlot,
                suppressImageEditSlot = suppressImageEditSlot,
            )
        modelDownloadOrchestrator.initializeWithStartupResult(startupResult)
        return startupResult
    }

    private fun augmentSd15QnnPackUtilities(
            utilities: List<LocalModelAsset>,
            suppressImageGenerationDownloads: Boolean,
            hasLocalImageGenerationSlot: Boolean,
        ): List<LocalModelAsset> {
            if (suppressImageGenerationDownloads || !hasLocalImageGenerationSlot) {
                return utilities.map(resolveSd15QnnPackCatalogAssetUseCase::invoke)
            }
            val resolved = utilities.map(resolveSd15QnnPackCatalogAssetUseCase::invoke)
            if (resolved.any { it.metadata.utilityType == UtilityType.SD15_QNN_PACK }) {
                return resolved
            }
            return resolved + resolveSd15QnnPackCatalogAssetUseCase.syntheticAsset()
        }
    }

private class CatalogResolution(
    val catalog: ParsedModelCatalog?,
    val earlyResult: DownloadModelsResult?,
)

private class DownloadSlotPlan(
    val suppressImageGenerationSlot: Boolean,
    val suppressImageEditSlot: Boolean,
    val slotAssignments: Map<ModelType, LocalModelAsset>,
    val utilityAssets: List<LocalModelAsset>,
    val packMemberAssets: List<LocalModelAsset>,
)

private class FilteredDownloadAssets(
    val filteredSlotAssignments: Map<ModelType, LocalModelAsset>,
    val filteredUtilityAssets: List<LocalModelAsset>,
    val imageGenPackMemberShas: Set<String>,
    val imageEditPackMemberShas: Set<String>,
    val excludedShaSet: Set<String>,
    val softDeletedAssets: List<LocalModelAsset>,
)

private class TierAwareDownloadAssets(
    val tierAwareSlotAssignments: Map<ModelType, LocalModelAsset>,
    val tierAwareUtilityAssets: List<LocalModelAsset>,
    val tierAwarePackMemberAssets: List<LocalModelAsset>,
)

private fun applyTierAwareDownloadFilter(
    catalog: ParsedModelCatalog,
    slotPlan: DownloadSlotPlan,
    filteredAssets: FilteredDownloadAssets,
    capabilities: LocalImageGenerationCapabilities,
): TierAwareDownloadAssets {
    val (tierAwareSlotAssignments, tierAwareUtilityAssets) =
        LocalImagePackDownloadPolicy.applyTierAwareFilter(
            catalog = catalog,
            capabilities = capabilities,
            slotAssignments = filteredAssets.filteredSlotAssignments,
            utilityAssets = filteredAssets.filteredUtilityAssets,
        )

    // Non-utility pack members that lost the single-asset-per-slot competition
    // (e.g. the SD 1.5 diffusion GGUF when SDXL occupies IMAGE_GENERATION) must
    // still be scanned and downloaded, or their pack stays permanently incomplete.
    val blockedPackMemberShas =
        LocalImagePackDownloadPolicy.blockedPackMemberSha256s(catalog, capabilities)
    val tierAwarePackMemberAssets =
        slotPlan.packMemberAssets.filter { asset ->
            asset.metadata.sha256 !in filteredAssets.excludedShaSet &&
                asset.metadata.sha256 !in blockedPackMemberShas
        }
    return TierAwareDownloadAssets(
        tierAwareSlotAssignments = tierAwareSlotAssignments,
        tierAwareUtilityAssets = tierAwareUtilityAssets,
        tierAwarePackMemberAssets = tierAwarePackMemberAssets,
    )
}
