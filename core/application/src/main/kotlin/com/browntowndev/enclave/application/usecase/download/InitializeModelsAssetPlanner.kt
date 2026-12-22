package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.usecase.modelconfig.SyncLocalModelRegistryUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncUtilityModelRegistryUseCase
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.download.resolveOptionalPackId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.download.QnnPackInstallerPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class InitializeModelsAssetPlanner(
    private val optionalPackDecisionPort: OptionalPackDecisionPort,
    private val localModelRepository: LocalModelPort,
    private val activeModelProvider: ActiveModelProviderPort,
    private val resolveSd15QnnPackCatalogAssetUseCase: ResolveSd15QnnPackCatalogAssetUseCase,
    private val syncLocalModelRegistryUseCase: SyncLocalModelRegistryUseCase,
    private val syncUtilityModelRegistryUseCase: SyncUtilityModelRegistryUseCase,
    private val qnnPackInstaller: QnnPackInstallerPort,
) {
    internal suspend fun resolveDeclinedAssetShas(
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

    internal suspend fun filterDownloadAssets(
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

    /**
     * Slot assignments surviving exclusion, API-assigned slots, and the unassigned-VISION
     * suppression (VISION is an API slot in onboarding but never gets a persisted API
     * assignment, so an unassigned VISION under an API MAIN must be suppressed here or a
     * later refresh resurrects the local vision download; an explicit local VISION
     * assignment always wins).
     */
    internal suspend fun filterSlotAssignments(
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

    /**
     * Utility assets for download: catalog utilities surviving suppression/exclusion,
     * plus pack-member utilities of unsuppressed image packs, variant-substituted
     * (on CPU-routed tiers the SD15 catalog row resolves to the MNN zip, and queueing
     * the raw catalog QNN row alongside it would download both zips).
     */
    // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal fun filterUtilityAssets(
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
    internal fun packUtilityAssets(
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

    /** Syncs already-downloaded slot, utility, and pack-member assets into the registry. */
    internal suspend fun syncAvailableAssets(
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
    internal suspend fun syncPackMemberAsset(asset: LocalModelAsset) {
        asset.configurations
            .flatMap { it.defaultAssignments }
            .distinct()
            .forEach { modelType ->
                syncLocalModelRegistryUseCase(modelType, asset, assignAsDefault = false)
            }
    }

    internal suspend fun persistUtilityAsset(asset: LocalModelAsset) {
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

internal fun augmentSd15QnnPackUtilities(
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
