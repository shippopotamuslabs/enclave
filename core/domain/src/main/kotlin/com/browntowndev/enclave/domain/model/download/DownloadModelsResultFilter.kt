package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Result-filtering helpers applied to [DownloadModelsResult] as part of startup download policy.
 */
object DownloadModelsResultFilter {
    /**
     * Excludes catalog pack members for [slot] from [result]'s download demand (`modelsToDownload`,
     * `utilityAssets`, `availableToRedownload`, and `optionalModelsToDownload`) while recording
     * resolved SHA-256 sets on the result.
     */
    fun excludePackMembersForSlot(
        slot: ModelType,
        result: DownloadModelsResult,
    ): DownloadModelsResult {
        val packMemberShas =
            when (slot) {
                ModelType.IMAGE_GENERATION ->
                    result.imageGenerationPackMemberSha256s.ifEmpty {
                        // Carried optionals participate too: on an already-retained result the
                        // pack members may live only in `optionalModelsToDownload` (ENC-910).
                        LocalImagePackMemberFilter.sha256sFromAssets(
                            result.modelsToDownload + result.utilityAssets + result.optionalModelsToDownload,
                        )
                    }
                ModelType.IMAGE_EDIT -> result.imageEditPackMemberSha256s
                else -> emptySet()
            }
        if (packMemberShas.isEmpty()) return result
        return result.copy(
            modelsToDownload = result.modelsToDownload.excludingShas(packMemberShas),
            utilityAssets = result.utilityAssets.excludingShas(packMemberShas),
            availableToRedownload = result.availableToRedownload.excludingShas(packMemberShas),
            optionalModelsToDownload = result.optionalModelsToDownload.excludingShas(packMemberShas),
            imageGenerationPackMemberSha256s =
                when (slot) {
                    ModelType.IMAGE_GENERATION -> packMemberShas
                    else -> result.imageGenerationPackMemberSha256s
                },
            imageEditPackMemberSha256s =
                when (slot) {
                    ModelType.IMAGE_EDIT -> packMemberShas
                    else -> result.imageEditPackMemberSha256s
                },
        )
    }

    /**
     * Retains only essential assets in the startup download demand (`allModels`,
     * `utilityAssets`, `modelsToDownload`, and `scanResult`). Optional assets
     * (local chat models, local image packs/QNN weights) never gate startup or
     * auto-start downloads in any state (ENC-855 rules 1 & 2).
     *
     * The stripped non-essential `modelsToDownload` assets are carried over in
     * `optionalModelsToDownload` (ENC-910) so the download screen can still offer
     * them per pack on an explicit Download tap; they stay out of every demand
     * field above. Idempotent: re-applying unions the already-carried optionals
     * with any still-present non-essential demand, distinct by SHA-256.
     *
     * Deliberately preserves `availableToRedownload` and pack-member SHA sets for
     * downstream Settings / catalog consumers, and preserves `scanResult.directoryError`.
     */
    fun retainEssentialsOnly(result: DownloadModelsResult): DownloadModelsResult {
        val essentialDownloadAssets = result.modelsToDownload.filter { it.metadata.requirement.isEssential }
        val essentialUtilities = result.utilityAssets.filter { it.metadata.requirement.isEssential }
        val essentialSlotModels = result.allModels.filterValues { it.metadata.requirement.isEssential }
        val essentialMissing = result.scanResult.missingModels.filter { it.metadata.requirement.isEssential }
        val essentialInvalid = result.scanResult.invalidModels.filter { it.metadata.requirement.isEssential }
        val essentialLocalZips = result.scanResult.localZipInstallModels.filter { it.metadata.requirement.isEssential }
        val essentialFileNames =
            (essentialDownloadAssets + essentialUtilities + essentialSlotModels.values + essentialMissing + essentialInvalid)
                .mapTo(mutableSetOf()) { it.metadata.localFileName }
        val essentialPartial = result.scanResult.partialDownloads.filterKeys { it in essentialFileNames }
        val essentialScan =
            result.scanResult.copy(
                missingModels = essentialMissing,
                partialDownloads = essentialPartial,
                invalidModels = essentialInvalid,
                localZipInstallModels = essentialLocalZips,
                allValid =
                    !result.scanResult.directoryError &&
                        essentialMissing.isEmpty() &&
                        essentialInvalid.isEmpty() &&
                        essentialPartial.isEmpty() &&
                        essentialLocalZips.isEmpty(),
            )
        val carriedOptionals = result.optionalAssetsToOffer
        return result.copy(
            allModels = essentialSlotModels,
            utilityAssets = essentialUtilities,
            modelsToDownload = essentialDownloadAssets,
            scanResult = essentialScan,
            optionalModelsToDownload = carriedOptionals,
        )
    }

    /** Single definition of pack-member exclusion, applied to every asset list on the result. */
    private fun List<LocalModelAsset>.excludingShas(shas: Set<String>): List<LocalModelAsset> =
        filter { asset -> asset.metadata.sha256 !in shas }
}
