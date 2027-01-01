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
        fun fromStorageValue(value: String?): OptionalPackDecision = entries.firstOrNull { it.storageValue == value } ?: NOT_CHOSEN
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

/** Facts for [resolveOptionalPackSettingsState]: decision state, completeness, soft-delete and registry facts, failed-download hit, and eligibility. */
data class OptionalPackSettingsInput(
    val decision: OptionalPackDecision,
    val isComplete: Boolean,
    val isDiffusionSoftDeleted: Boolean,
    val areUtilityRegistryEntriesAbsent: Boolean,
    val hasFailedDownload: Boolean,
    val isEligible: Boolean,
)

/**
 * Derives the settings-row policy for one optional pack from its decision state,
 * completeness, soft-delete and registry facts, failed-download hit, and eligibility.
 * Pure derivation; callers fetch the facts.
 */
fun resolveOptionalPackSettingsState(input: OptionalPackSettingsInput): OptionalPackSettingsState {
    val needsDownloadAction =
        input.isDiffusionSoftDeleted ||
            input.areUtilityRegistryEntriesAbsent ||
            !input.isComplete
    val isRegistered = !input.isDiffusionSoftDeleted && !input.areUtilityRegistryEntriesAbsent
    val status =
        resolveOptionalPackStatus(
            decision = input.decision,
            isComplete = input.isComplete,
            isRegistered = isRegistered,
            hasFailedDownload = input.hasFailedDownload,
        )
    val showDownloadAction =
        input.isEligible &&
            (input.hasFailedDownload || needsDownloadAction)
    return OptionalPackSettingsState(
        status = status,
        showDownloadAction = showDownloadAction,
    )
}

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

/**
 * Resolves the canonical catalog `packId` for [asset], or `null` when no step matches.
 *
 * Precedence: registry descriptor, then QNN utility pack (metadata utility type,
 * [qnnUtilityLookup], or catalog-variant inference via [QnnPackResolution.packIdFor]),
 * then a catalog diffusion member with a matching sha. QNN utility assets resolve
 * even when [catalog] is null; non-diffusion catalog members return null when
 * checking slot packs and no earlier step matches.
 */
fun resolveCatalogPackId(
    asset: LocalModelAsset,
    catalog: ParsedModelCatalog?,
    qnnUtilityLookup: QnnPackUtilityLookup = QnnPackUtilityLookup.EMPTY,
): String? {
    LocalImageGenerationModelRegistry.descriptorFor(asset)?.packId?.let { return it }
    QnnPackResolution.packIdFor(asset, qnnUtilityLookup)?.let { return it }
    return catalog
        ?.packs
        ?.firstOrNull { pack ->
            pack.members.any { member ->
                member.role == ModelPackRole.DIFFUSION &&
                    member.asset.metadata.sha256
                        .equals(asset.metadata.sha256, ignoreCase = true)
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
    qnnUtilityLookup: QnnPackUtilityLookup = QnnPackUtilityLookup.EMPTY,
): String? {
    if (asset.metadata.requirement.isEssential) {
        return null
    }
    return resolveCatalogPackId(asset, catalog, qnnUtilityLookup)
        ?: asset.metadata.remoteFileName
            .takeIf { it.isNotBlank() }
            ?.let { "asset:$it" }
}
