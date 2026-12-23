package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.inference.ModelType

data class ParsedModelCatalog(
    val assets: List<LocalModelAsset>,
    val packs: List<ModelPack>,
) {
    fun packById(packId: String): ModelPack? = packs.firstOrNull { it.packId == packId }

    fun memberFileNamesForPack(packId: String): Set<String> =
        packById(packId)?.members?.mapTo(mutableSetOf()) { it.asset.metadata.localFileName } ?: emptySet()

    fun isPackMemberAsset(asset: LocalModelAsset): Boolean =
        packs.any { pack ->
            pack.members.any { member ->
                member.asset.metadata.sha256.equals(asset.metadata.sha256, ignoreCase = true)
            }
        }

    /**
     * Canonical optional-pack decision keys for this catalog: every non-essential pack id plus
     * every standalone non-essential asset key. Pack members are keyed by their pack. Standalone
     * assets resolve via resolveOptionalPackId, falling back to asset:localFileName and then
     * asset:sha256 so the keys match the download-screen and in-feature surfaces.
     */
    fun optionalPackDecisionIds(): Set<String> =
        buildSet {
            for (pack in packs) {
                if (!pack.isEssential) {
                    add(pack.packId)
                }
            }
            for (asset in assets) {
                if (asset.metadata.requirement.isEssential || isPackMemberAsset(asset)) {
                    continue
                }
                val packId =
                    resolveOptionalPackId(asset, this@ParsedModelCatalog)
                        ?: asset.metadata.localFileName.takeIf { it.isNotBlank() }?.let { "asset:$it" }
                        ?: "asset:${asset.metadata.sha256}"
                add(packId)
            }
        }

    fun packMemberSha256sForSlot(slot: ModelType): Set<String> =
        packs
            .filter { it.slot == slot }
            .flatMap { pack -> pack.members.map { it.asset.metadata.sha256 } }
            .toSet()
}

data class DownloadCatalogSlice(
    val slotAssignments: Map<ModelType, LocalModelAsset>,
    val utilityAssets: List<LocalModelAsset>,
    val suppressedPackIds: Set<String>,
    /**
     * Non-utility pack members (e.g. diffusion weights) that lost the single-asset-per-slot
     * competition in [slotAssignments]. They still belong to an unsuppressed pack and must be
     * scanned/downloaded, otherwise a pack like SD 1.5 stays permanently incomplete whenever
     * another pack (SDXL) occupies the same slot.
     */
    val packMemberAssets: List<LocalModelAsset> = emptyList(),
)

fun filterForDownload(
    catalog: ParsedModelCatalog,
    suppressImageGenerationSlot: Boolean,
    suppressImageEditSlot: Boolean = false,
): DownloadCatalogSlice {
    val imageGenPackMemberShas = catalog.packMemberSha256sForSlot(ModelType.IMAGE_GENERATION)
    val imageEditPackMemberShas = catalog.packMemberSha256sForSlot(ModelType.IMAGE_EDIT)
    val suppressedPackIds =
        suppressedPackIdsFor(
            catalog = catalog,
            slot = ModelType.IMAGE_GENERATION,
            suppress = suppressImageGenerationSlot,
        ) +
            suppressedPackIdsFor(
                catalog = catalog,
                slot = ModelType.IMAGE_EDIT,
                suppress = suppressImageEditSlot,
            )

    val slotAssignments = mutableMapOf<ModelType, LocalModelAsset>()
    val utilityAssets = mutableListOf<LocalModelAsset>()

    for (asset in catalog.assets) {
        if (asset.metadata.utilityType != null) {
            if (
                includeUtility(
                    asset = asset,
                    imageGenPackMemberShas = imageGenPackMemberShas,
                    imageEditPackMemberShas = imageEditPackMemberShas,
                    suppressImageGenerationSlot = suppressImageGenerationSlot,
                    suppressImageEditSlot = suppressImageEditSlot,
                )
            ) {
                utilityAssets += asset
            }
        } else {
            assignSlotConfigurations(
                asset = asset,
                slotAssignments = slotAssignments,
                suppressImageGenerationSlot = suppressImageGenerationSlot,
                suppressImageEditSlot = suppressImageEditSlot,
            )
        }
    }

    val selectedSlotShas = slotAssignments.values.mapTo(mutableSetOf()) { it.metadata.sha256 }
    val packMemberAssets =
        catalog.assets.filter { asset ->
            isKeptPackMemberAsset(
                asset = asset,
                selectedSlotShas = selectedSlotShas,
                imageGenPackMemberShas = imageGenPackMemberShas,
                imageEditPackMemberShas = imageEditPackMemberShas,
                suppressImageGenerationSlot = suppressImageGenerationSlot,
                suppressImageEditSlot = suppressImageEditSlot,
            )
        }

    return DownloadCatalogSlice(
        slotAssignments = slotAssignments,
        utilityAssets = utilityAssets,
        suppressedPackIds = suppressedPackIds,
        packMemberAssets = packMemberAssets,
    )
}

/** Pack ids occupying [slot], suppressed (excluded from download) only when [suppress] is set. */
private fun suppressedPackIdsFor(
    catalog: ParsedModelCatalog,
    slot: ModelType,
    suppress: Boolean,
): Set<String> {
    if (!suppress) {
        return emptySet()
    }
    return catalog.packs
        .filter { it.slot == slot }
        .mapTo(mutableSetOf()) { it.packId }
}

/** Whether a utility asset survives the image-slot suppression flags for its pack membership. */
private fun includeUtility(
    asset: LocalModelAsset,
    imageGenPackMemberShas: Set<String>,
    imageEditPackMemberShas: Set<String>,
    suppressImageGenerationSlot: Boolean,
    suppressImageEditSlot: Boolean,
): Boolean {
    val sha = asset.metadata.sha256
    return when {
        sha in imageGenPackMemberShas -> !suppressImageGenerationSlot
        sha in imageEditPackMemberShas -> !suppressImageEditSlot
        else -> true
    }
}

/** Records every unsuppressed default assignment of [asset] into [slotAssignments]. */
private fun assignSlotConfigurations(
    asset: LocalModelAsset,
    slotAssignments: MutableMap<ModelType, LocalModelAsset>,
    suppressImageGenerationSlot: Boolean,
    suppressImageEditSlot: Boolean,
) {
    for (config in asset.configurations) {
        for (modelType in config.defaultAssignments) {
            if (
                includeSlot(
                    modelType = modelType,
                    suppressImageGenerationSlot = suppressImageGenerationSlot,
                    suppressImageEditSlot = suppressImageEditSlot,
                )
            ) {
                slotAssignments[modelType] = asset
            }
        }
    }
}

/** Whether a slot assignment for [modelType] survives the image-slot suppression flags. */
private fun includeSlot(
    modelType: ModelType,
    suppressImageGenerationSlot: Boolean,
    suppressImageEditSlot: Boolean,
): Boolean =
    when (modelType) {
        ModelType.IMAGE_GENERATION -> !suppressImageGenerationSlot
        ModelType.IMAGE_EDIT -> !suppressImageEditSlot
        else -> true
    }

/**
 * Whether a non-utility pack member that lost the slot competition must still be
 * scanned and downloaded: not already selected for a slot, and a member of an
 * unsuppressed image pack.
 */
private fun isKeptPackMemberAsset(
    asset: LocalModelAsset,
    selectedSlotShas: Set<String>,
    imageGenPackMemberShas: Set<String>,
    imageEditPackMemberShas: Set<String>,
    suppressImageGenerationSlot: Boolean,
    suppressImageEditSlot: Boolean,
): Boolean {
    val sha = asset.metadata.sha256
    return asset.metadata.utilityType == null &&
        sha !in selectedSlotShas &&
        (
            (sha in imageGenPackMemberShas && !suppressImageGenerationSlot) ||
                (sha in imageEditPackMemberShas && !suppressImageEditSlot)
        )
}
