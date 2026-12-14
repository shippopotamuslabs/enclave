package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Result of checkModels containing both the scan result and models that need downloading.
 * This eliminates duplicate scanning in startDownloads.
 */
data class DownloadModelsResult(
    val allModels: Map<ModelType, LocalModelAsset>,
    val utilityAssets: List<LocalModelAsset> = emptyList(),
    val modelsToDownload: List<LocalModelAsset>,
    val scanResult: ModelScanResult,
    /**
     * Models that were previously downloaded but soft-deleted by the user.
     * These are available for re-download and should be shown in the UI
     * as "Available for Download" (separate from "Needs Download").
     *
     * A soft-deleted model is identified by: LocalModelEntity exists but has 0 configs.
     * The model is NOT passed to CheckModelsUseCase for file scanning because
     * the missing file would trigger an unwanted re-download.
     */
    val availableToRedownload: List<LocalModelAsset> = emptyList(),
    /**
     * SHA-256 hashes of all members in [ModelType.IMAGE_GENERATION] catalog packs.
     * Populated at init from `modelPacks[]` so API onboarding can exclude the full pack without hardcoded policy.
     */
    val imageGenerationPackMemberSha256s: Set<String> = emptySet(),
    /**
     * SHA-256 hashes of all members in [ModelType.IMAGE_EDIT] catalog packs.
     */
    val imageEditPackMemberSha256s: Set<String> = emptySet(),
) {
    /** Whether any essential (mandatory startup-gating) asset still needs downloading. */
    val hasMissingEssentials: Boolean
        get() = modelsToDownload.any { it.metadata.requirement.isEssential }

    /**
     * Retains only essential assets in the startup download demand (`allModels`,
     * `utilityAssets`, `modelsToDownload`, and `scanResult`). Optional assets
     * (local chat models, local image packs/QNN weights) never gate startup or
     * auto-start downloads in any state (ENC-855 rules 1 & 2).
     *
     * Preserves `availableToRedownload` and pack-member SHA sets for downstream
     * Settings / catalog consumers, and preserves `scanResult.directoryError`.
     */
    fun essentialsOnly(): DownloadModelsResult {
        val essentialDownloadAssets = modelsToDownload.filter { it.metadata.requirement.isEssential }
        val essentialUtilities = utilityAssets.filter { it.metadata.requirement.isEssential }
        val essentialSlotModels = allModels.filterValues { it.metadata.requirement.isEssential }
        val essentialMissing = scanResult.missingModels.filter { it.metadata.requirement.isEssential }
        val essentialInvalid = scanResult.invalidModels.filter { it.metadata.requirement.isEssential }
        val essentialFileNames =
            (essentialDownloadAssets + essentialUtilities + essentialSlotModels.values + essentialMissing + essentialInvalid)
                .mapTo(mutableSetOf()) { it.metadata.localFileName }
        val essentialPartial = scanResult.partialDownloads.filterKeys { it in essentialFileNames }
        val essentialScan =
            scanResult.copy(
                missingModels = essentialMissing,
                partialDownloads = essentialPartial,
                invalidModels = essentialInvalid,
                allValid =
                    !scanResult.directoryError &&
                        essentialMissing.isEmpty() &&
                        essentialInvalid.isEmpty() &&
                        essentialPartial.isEmpty(),
            )
        return copy(
            allModels = essentialSlotModels,
            utilityAssets = essentialUtilities,
            modelsToDownload = essentialDownloadAssets,
            scanResult = essentialScan,
        )
    }
}
