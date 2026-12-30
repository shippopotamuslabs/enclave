package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.usecase.modelconfig.PruneStaleLocalModelsUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncLocalModelRegistryUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncUtilityModelRegistryUseCase
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.LocalImagePackDownloadPolicy
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities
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
    // ENC-943 (LongParameterList, 13 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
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
        private val pruneStaleLocalModelsUseCase: PruneStaleLocalModelsUseCase,
        private val ioDispatcher: CoroutineDispatcher,
    ) {
        private val assetPlanner =
            InitializeModelsAssetPlanner(
                optionalPackDecisionPort = optionalPackDecisionPort,
                localModelRepository = localModelRepository,
                activeModelProvider = activeModelProvider,
                resolveSd15QnnPackCatalogAssetUseCase = resolveSd15QnnPackCatalogAssetUseCase,
                syncLocalModelRegistryUseCase = syncLocalModelRegistryUseCase,
                syncUtilityModelRegistryUseCase = syncUtilityModelRegistryUseCase,
                qnnPackInstaller = qnnPackInstaller,
            )
        private val catalogChecker =
            InitializeModelsCatalogChecker(
                modelConfigFetcher = modelConfigFetcher,
                activeModelProvider = activeModelProvider,
                localModelRepository = localModelRepository,
                gpuCapabilityPort = gpuCapabilityPort,
                capabilityPort = capabilityPort,
                checkModelsUseCase = checkModelsUseCase,
                modelDownloadOrchestrator = modelDownloadOrchestrator,
                assetPlanner = assetPlanner,
                pruneStaleLocalModelsUseCase = pruneStaleLocalModelsUseCase,
            )

        /**
         * Executes the model initialization logic.
         * @return DownloadModelsResult containing which models need to be downloaded
         */
        open suspend operator fun invoke(): DownloadModelsResult =
            withContext(ioDispatcher) {
                catalogChecker.checkModelsResult()
            }

    }

internal class CatalogResolution(
    val catalog: ParsedModelCatalog?,
    val earlyResult: DownloadModelsResult?,
)

internal class DownloadSlotPlan(
    val suppressImageGenerationSlot: Boolean,
    val suppressImageEditSlot: Boolean,
    val slotAssignments: Map<ModelType, LocalModelAsset>,
    val utilityAssets: List<LocalModelAsset>,
    val packMemberAssets: List<LocalModelAsset>,
)

internal class FilteredDownloadAssets(
    val filteredSlotAssignments: Map<ModelType, LocalModelAsset>,
    val filteredUtilityAssets: List<LocalModelAsset>,
    val imageGenPackMemberShas: Set<String>,
    val imageEditPackMemberShas: Set<String>,
    val excludedShaSet: Set<String>,
    val softDeletedAssets: List<LocalModelAsset>,
)

internal class TierAwareDownloadAssets(
    val tierAwareSlotAssignments: Map<ModelType, LocalModelAsset>,
    val tierAwareUtilityAssets: List<LocalModelAsset>,
    val tierAwarePackMemberAssets: List<LocalModelAsset>,
)

internal fun applyTierAwareDownloadFilter(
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
