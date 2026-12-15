package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry

/**
 * Lifecycle state of a single optional pack batch on the model download screen.
 */
enum class OptionalPackDownloadStatus {
    IDLE,
    QUEUED,
    DOWNLOADING,
    FINALIZING,
    COMPLETE,
    FAILED,
    SKIPPED,
}

/**
 * Identifies which isolated download batch the single WorkManager queue is currently executing.
 */
sealed interface DownloadBatchTarget {
    data object Essential : DownloadBatchTarget

    data class Optional(
        val packId: String,
    ) : DownloadBatchTarget
}

/**
 * Domain grouping of one user-selectable optional pack/model on the download screen.
 */
data class OptionalDownloadPack(
    val packId: String,
    val displayName: String,
    val assets: List<LocalModelAsset>,
    val totalBytes: Long,
) {
    val fileShas: Set<String>
        get() = assets.mapTo(mutableSetOf()) { it.metadata.sha256.lowercase() }
}

/**
 * Download-screen execution plan separating mandatory essentials from opt-in optionals.
 */
data class DownloadScreenPlan(
    val essentialModelsResult: DownloadModelsResult,
    val optionalPacks: List<OptionalDownloadPack>,
) {
    val hasMissingEssentials: Boolean
        get() = essentialModelsResult.modelsToDownload.isNotEmpty()
}

/**
 * Pure domain planner encapsulating ENC-855 / ENC-856 bucket separation, pack grouping,
 * isolated batch slicing, and failure containment / gate-exit rules.
 */
object DownloadScreenPlanner {
    fun buildPlan(modelsResult: DownloadModelsResult): DownloadScreenPlan {
        val optionalAssets = modelsResult.modelsToDownload.filterNot { it.metadata.requirement.isEssential }
        val essentialModelsResult = DownloadModelsResultFilter.retainEssentialsOnly(modelsResult)
        val qnnUtilityLookup =
            QnnPackResolution.buildUtilityLookup(modelsResult.utilityAssets + optionalAssets)
        val packsById = linkedMapOf<String, MutableList<LocalModelAsset>>()
        for (asset in optionalAssets) {
            val packId = resolveDownloadOptionalPackId(asset, qnnUtilityLookup) ?: continue
            packsById.getOrPut(packId) { mutableListOf() }.add(asset)
        }
        val optionalPacks =
            packsById.entries.map { (packId, assets) ->
                val uniqueAssets = assets.distinctBy { it.metadata.sha256.lowercase() }
                OptionalDownloadPack(
                    packId = packId,
                    displayName = resolvePackDisplayName(uniqueAssets),
                    assets = uniqueAssets,
                    totalBytes =
                        uniqueAssets
                            .flatMap { it.metadata.requiredArtifacts() }
                            .distinctBy { it.localFileName.lowercase() to it.sha256.lowercase() }
                            .sumOf { it.sizeInBytes },
                )
            }
        return DownloadScreenPlan(
            essentialModelsResult = essentialModelsResult,
            optionalPacks = optionalPacks,
        )
    }

    /**
     * Produces a batch-scoped [DownloadModelsResult] restricted to [targetAssets] for executing an
     * isolated optional download batch. `allModels` and `utilityAssets` intentionally contain only
     * [targetAssets] rather than acting as a global disk-presence map (unlike [buildPlan], which
     * uses [DownloadModelsResultFilter.retainEssentialsOnly] to preserve already-present
     * essentials). Callers must not read the sliced `allModels`/`utilityAssets` as global presence.
     */
    fun sliceForAssets(
        modelsResult: DownloadModelsResult,
        targetAssets: List<LocalModelAsset>,
    ): DownloadModelsResult {
        val targetShas = targetAssets.mapTo(mutableSetOf()) { it.metadata.sha256.lowercase() }
        val allAssetsMatch =
            targetAssets.size == modelsResult.modelsToDownload.size &&
                modelsResult.modelsToDownload.all { it.metadata.sha256.lowercase() in targetShas } &&
                modelsResult.allModels.values.all { it.metadata.sha256.lowercase() in targetShas } &&
                modelsResult.utilityAssets.all { it.metadata.sha256.lowercase() in targetShas }
        if (allAssetsMatch) {
            return modelsResult
        }
        val targetFileNames =
            targetAssets
                .flatMap { asset -> asset.metadata.requiredArtifacts().map { it.localFileName } }
                .toSet()
        val scan = modelsResult.scanResult
        val slicedMissing = scan.missingModels.filter { it.metadata.sha256.lowercase() in targetShas }
        val slicedInvalid = scan.invalidModels.filter { it.metadata.sha256.lowercase() in targetShas }
        val slicedLocalZips = scan.localZipInstallModels.filter { it.metadata.sha256.lowercase() in targetShas }
        val slicedPartials = scan.partialDownloads.filterKeys { it in targetFileNames }
        return modelsResult.copy(
            allModels = modelsResult.allModels.filterValues { it.metadata.sha256.lowercase() in targetShas },
            utilityAssets = modelsResult.utilityAssets.filter { it.metadata.sha256.lowercase() in targetShas },
            modelsToDownload = targetAssets.distinctBy { it.metadata.sha256.lowercase() },
            scanResult =
                ModelScanResult(
                    missingModels = slicedMissing,
                    partialDownloads = slicedPartials,
                    allValid =
                        !scan.directoryError &&
                            slicedMissing.isEmpty() &&
                            slicedInvalid.isEmpty() &&
                            slicedPartials.isEmpty() &&
                            slicedLocalZips.isEmpty(),
                    directoryError = scan.directoryError,
                    invalidModels = slicedInvalid,
                    localZipInstallModels = slicedLocalZips,
                ),
        )
    }

    /**
     * Essentials gate leaving the download screen; optional pack failures, skips, or
     * in-progress states never block leaving once essentials are satisfied.
     */
    fun canLeaveDownloadScreen(
        essentialsStatus: DownloadStatus,
        hasMissingEssentials: Boolean,
        hasInitialError: Boolean,
    ): Boolean = !hasInitialError && (!hasMissingEssentials || essentialsStatus == DownloadStatus.READY)

    fun shouldAutoNavigate(
        hasOptionalPacks: Boolean,
        canLeave: Boolean,
    ): Boolean = !hasOptionalPacks && canLeave

    private fun resolveDownloadOptionalPackId(
        asset: LocalModelAsset,
        qnnUtilityLookup: QnnPackUtilityLookup,
    ): String? {
        if (asset.metadata.requirement.isEssential) {
            return null
        }
        val qnnPackId =
            when (QnnPackResolution.resolveUtilityType(asset, qnnUtilityLookup)) {
                UtilityType.SD15_QNN_PACK -> LocalImagePackIds.SD15
                UtilityType.SDXL_QNN_PACK -> LocalImagePackIds.SDXL
                UtilityType.JUGGERNAUT_XL_QNN_PACK -> LocalImagePackIds.JUGGERNAUT
                else -> null
            }
        return qnnPackId
            ?: resolveOptionalPackId(asset, catalog = null)
            ?: asset.metadata.localFileName.takeIf { it.isNotBlank() }?.let { "asset:$it" }
            ?: "asset:${asset.metadata.sha256}"
    }

    private fun resolvePackDisplayName(assets: List<LocalModelAsset>): String {
        for (asset in assets) {
            LocalImageGenerationModelRegistry.descriptorFor(asset)?.displayName?.let { return it }
        }
        for (asset in assets) {
            asset.metadata.displayName.takeIf { it.isNotBlank() }?.let { return it }
            asset.configurations.firstOrNull()?.displayName?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val first = assets.firstOrNull() ?: return ""
        return first.metadata.utilityType?.displayName() ?: first.metadata.localFileName
    }
}
