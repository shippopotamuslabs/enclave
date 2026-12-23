package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.UtilityType

/** Whether a utility asset is suppressed by an image-slot suppression flag or exclusion. */
internal fun isUtilitySuppressed(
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

/** Soft-deleted assets still present in the remote catalog, with refreshed sources. */
internal fun availableSoftDeletedAssets(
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
