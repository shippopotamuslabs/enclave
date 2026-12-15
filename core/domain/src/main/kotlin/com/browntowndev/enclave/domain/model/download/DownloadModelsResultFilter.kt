package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Result-filtering helpers applied to [DownloadModelsResult] as part of startup download policy.
 */
object DownloadModelsResultFilter {
    /**
     * Excludes catalog pack members for [slot] from [result]'s download demand (`modelsToDownload`,
     * `utilityAssets`, and `availableToRedownload`) while recording resolved SHA-256 sets on the result.
     */
    fun excludePackMembersForSlot(
        slot: ModelType,
        result: DownloadModelsResult,
    ): DownloadModelsResult {
        val packMemberShas =
            when (slot) {
                ModelType.IMAGE_GENERATION ->
                    result.imageGenerationPackMemberSha256s.ifEmpty {
                        LocalImagePackMemberFilter.sha256sFromAssets(result.modelsToDownload + result.utilityAssets)
                    }
                ModelType.IMAGE_EDIT -> result.imageEditPackMemberSha256s
                else -> emptySet()
            }
        if (packMemberShas.isEmpty()) return result
        return result.copy(
            modelsToDownload =
                result.modelsToDownload.filter { asset ->
                    asset.metadata.sha256 !in packMemberShas
                },
            utilityAssets =
                result.utilityAssets.filter { asset ->
                    asset.metadata.sha256 !in packMemberShas
                },
            availableToRedownload =
                result.availableToRedownload.filter { asset ->
                    asset.metadata.sha256 !in packMemberShas
                },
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
        return result.copy(
            allModels = essentialSlotModels,
            utilityAssets = essentialUtilities,
            modelsToDownload = essentialDownloadAssets,
            scanResult = essentialScan,
        )
    }
}
