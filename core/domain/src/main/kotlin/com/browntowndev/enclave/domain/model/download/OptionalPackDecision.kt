package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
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

fun resolveOptionalPackStatus(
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
 * Resolves the canonical catalog `packId` for [asset], or `null` when [asset] does not belong
 * to a catalog pack (including non-diffusion pack members when checking slot packs).
 */
fun resolveCatalogPackId(
    asset: LocalModelAsset,
    catalog: ParsedModelCatalog?,
): String? {
    LocalImageGenerationModelRegistry.descriptorFor(asset)?.packId?.let { return it }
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
