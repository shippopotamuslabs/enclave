package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.LocalImagePackDownloadPolicy
import com.browntowndev.enclave.domain.model.download.LocalImagePackMemberFilter
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.download.filterForDownload
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.port.media.GpuCapabilityPort
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.modelconfig.PruneStaleLocalModelsUseCase

// ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class InitializeModelsCatalogChecker(
    private val modelConfigFetcher: ModelConfigFetcherPort,
    private val activeModelProvider: ActiveModelProviderPort,
    private val localModelRepository: LocalModelPort,
    private val gpuCapabilityPort: GpuCapabilityPort,
    private val capabilityPort: LocalImageGenerationCapabilityPort,
    private val checkModelsUseCase: CheckModelsUseCase,
    private val modelDownloadOrchestrator: ModelDownloadOrchestratorPort,
    private val assetPlanner: InitializeModelsAssetPlanner,
    private val pruneStaleLocalModelsUseCase: PruneStaleLocalModelsUseCase,
) {
    /**
     * Returns the full DownloadModelsResult including scan result and models to download.
     * This allows passing scan results downstream to avoid duplicate scanning.
     */
    internal suspend fun checkModelsResult(): DownloadModelsResult {
        val localImageGenerationSupported = gpuCapabilityPort.isLocalImageGenerationSupported()
        val mainIsApi =
            activeModelProvider.getActiveConfiguration(ModelType.MAIN)?.isLocal == false

        val catalogResolution = resolveCatalogWithFallback(localImageGenerationSupported)
        catalogResolution.earlyResult?.let { return it }
        val catalog = checkNotNull(catalogResolution.catalog)

        // ENC-1313: this point is only reached after a successful catalog
        // load (the failure path returns an early result above), so stale
        // catalog-sourced entries can be pruned before slots are planned
        // and downloaded replacements are synced into the cleared slots.
        pruneStaleLocalModelsUseCase(catalog)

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
            assetPlanner.filterDownloadAssets(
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

    internal suspend fun resolveCatalogWithFallback(localImageGenerationSupported: Boolean): CatalogResolution {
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

    internal suspend fun planDownloadSlots(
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
            assetPlanner.augmentSd15QnnPackUtilities(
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

    internal suspend fun completeCheckModelsResult(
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

        assetPlanner.syncAvailableAssets(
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
    internal suspend fun currentLocalModels(): Map<ModelType, LocalModelAsset> =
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
     * Whether local downloads for an image slot must be suppressed. Besides an
     * explicit API assignment for the slot itself, an unassigned image slot is
     * suppressed when MAIN is API: API onboarding assigns only text slots
     * (BulkAssignApiProviderUseCase), so image slots stay unassigned when the
     * user skips media setup, and without this a later run (e.g. the download
     * screen's refresh) would resurrect local image pack downloads. An explicit
     * local image assignment always wins over the MAIN-API signal.
     */
    internal suspend fun isImageSlotSuppressed(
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

    internal suspend fun handleCatalogFetchFailure(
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

    internal fun finalizeStartupResult(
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
}
