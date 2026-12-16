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
     * Missing non-essential assets carried for the download screen's optional-pack offer
     * (ENC-910). Startup demand ([modelsToDownload], [allModels], [utilityAssets]) stays
     * essentials-only via `DownloadModelsResultFilter.retainEssentialsOnly`, which moves
     * the stripped optionals here instead of discarding them. These assets never gate
     * entry, never auto-start, and are downloaded only on an explicit per-pack Download tap.
     */
    val optionalModelsToDownload: List<LocalModelAsset> = emptyList(),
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
     * Every non-essential asset the download screen may offer, whichever shape carries it:
     * [modelsToDownload] on an unfiltered result or [optionalModelsToDownload] after
     * essentials-only retention (ENC-910). Demand optionals come first, then carried-only
     * optionals, distinct by SHA-256 (case-insensitive). Essentials are never offered, even
     * if one is misplaced in [optionalModelsToDownload]. This is the single home for the
     * two-shape union consumed by `DownloadScreenPlanner.buildPlan` and
     * `DownloadModelsResultFilter.retainEssentialsOnly`.
     */
    val optionalAssetsToOffer: List<LocalModelAsset>
        get() =
            (modelsToDownload + optionalModelsToDownload)
                .filterNot { it.metadata.requirement.isEssential }
                .distinctBy { it.metadata.sha256.lowercase() }
}
