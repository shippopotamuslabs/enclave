package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry

/**
 * Persisted user decision for an optional model pack or standalone optional local model.
 */
enum class OptionalPackDecision(
    val storageValue: String,
) {
    NOT_CHOSEN("not_chosen"),
    DECLINED("declined"),
    CHOSEN("chosen"),
    ;

    companion object {
        fun fromStorageValue(value: String?): OptionalPackDecision =
            entries.firstOrNull { it.storageValue == value } ?: NOT_CHOSEN
    }
}

/**
 * Derived Settings/feature status combining the persisted [OptionalPackDecision] with
 * current disk completeness, registry state, and active download failure state.
 */
enum class OptionalPackStatus {
    NOT_CHOSEN,
    DECLINED,
    CHOSEN,
    DOWNLOADED,
    FAILED,
}

internal fun resolveOptionalPackStatus(
    decision: OptionalPackDecision,
    isComplete: Boolean,
    isRegistered: Boolean,
    hasFailedDownload: Boolean,
): OptionalPackStatus =
    when {
        isComplete && isRegistered -> OptionalPackStatus.DOWNLOADED
        decision == OptionalPackDecision.DECLINED -> OptionalPackStatus.DECLINED
        hasFailedDownload -> OptionalPackStatus.FAILED
        decision == OptionalPackDecision.CHOSEN -> OptionalPackStatus.CHOSEN
        else -> OptionalPackStatus.NOT_CHOSEN
    }

/**
 * Settings-row policy derived from one pack's facts (ENC-876): its derived
 * status and whether the download action shows.
 */
data class OptionalPackSettingsState(
    val status: OptionalPackStatus,
    val showDownloadAction: Boolean,
)

/**
 * Derives the settings-row policy for one optional pack from its decision state,
 * completeness, soft-delete and registry facts, failed-download hit, and eligibility.
 * Pure derivation; callers fetch the facts.
 */
fun resolveOptionalPackSettingsState(
    decision: OptionalPackDecision,
    isComplete: Boolean,
    isDiffusionSoftDeleted: Boolean,
    areUtilityRegistryEntriesAbsent: Boolean,
    hasFailedDownload: Boolean,
    isEligible: Boolean,
): OptionalPackSettingsState {
    val needsDownloadAction =
        isDiffusionSoftDeleted ||
            areUtilityRegistryEntriesAbsent ||
            !isComplete
    val isRegistered = !isDiffusionSoftDeleted && !areUtilityRegistryEntriesAbsent
    val status =
        resolveOptionalPackStatus(
            decision = decision,
            isComplete = isComplete,
            isRegistered = isRegistered,
            hasFailedDownload = hasFailedDownload,
        )
    val showDownloadAction =
        isEligible &&
            (hasFailedDownload || needsDownloadAction)
    return OptionalPackSettingsState(
        status = status,
        showDownloadAction = showDownloadAction,
    )
}

/**
 * Resolves the canonical catalog `packId` for [asset], or `null` when [asset] does not belong
 * to a catalog pack (including non-diffusion pack members when checking slot packs).
 */
/**
 * Canonical pack id for a QNN utility pack type, or null for other utility types.
 * Single source of truth for the utility-type to pack mapping (ENC-877).
 */
fun imagePackIdForUtilityType(utilityType: UtilityType?): String? =
    when (utilityType) {
        UtilityType.SD15_QNN_PACK -> LocalImagePackIds.SD15
        UtilityType.SDXL_QNN_PACK -> LocalImagePackIds.SDXL
        UtilityType.JUGGERNAUT_XL_QNN_PACK -> LocalImagePackIds.JUGGERNAUT
        else -> null
    }

fun resolveCatalogPackId(
    asset: LocalModelAsset,
    catalog: ParsedModelCatalog?,
): String? {
    LocalImageGenerationModelRegistry.descriptorFor(asset)?.packId?.let { return it }
    imagePackIdForUtilityType(asset.metadata.utilityType)?.let { return it }
    return catalog?.packs
        ?.firstOrNull { pack ->
            pack.members.any { member ->
                member.role == ModelPackRole.DIFFUSION &&
                    member.asset.metadata.sha256.equals(asset.metadata.sha256, ignoreCase = true)
            }
        }?.packId
}

/**
 * Resolves the canonical optional-pack decision key for [asset], or `null` for essential assets.
 *
 * Known image packs resolve to their catalog `packId`; standalone optional local models resolve
 * to `"asset:<remoteFileName>"`.
 */
fun resolveOptionalPackId(
    asset: LocalModelAsset,
    catalog: ParsedModelCatalog?,
): String? {
    if (asset.metadata.requirement.isEssential) {
        return null
    }
    return resolveCatalogPackId(asset, catalog)
        ?: asset.metadata.remoteFileName.takeIf { it.isNotBlank() }?.let { "asset:$it" }
}
