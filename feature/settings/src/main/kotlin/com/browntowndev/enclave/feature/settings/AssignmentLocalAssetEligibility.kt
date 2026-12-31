package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry

/**
 * Local candidates for an assignment slot, filtered by slot capability family
 * (ENC-867). Diffusion identity is the mapper-resolved `imageGenerationPackId`:
 * non-null for any asset whose registry descriptor or catalog config id
 * identifies a diffusion pack, so an image model never leaks into a chat
 * picker because its persisted SHA drifted from the registry pin. Chat slots
 * (Default, Crew Mode drafts/Main/Final) list only non-diffusion
 * assets; image slots list only diffusion assets serving that slot — declared
 * assignments win where present (Juggernaut catalogs as Image Edit only),
 * otherwise the registry's assignable slots for the pack decide; every other
 * slot family (Vision, TTS, Live Voice, video, music, Unassigned) lists no
 * local models.
 */
internal fun selectableLocalAssetsForSlot(
    modelType: ModelTypeUi,
    assets: List<LocalModelAssetUi>,
    modelPacks: List<ModelPackUi> = emptyList(),
): List<LocalModelAssetUi> =
    when (modelType) {
        ModelTypeUi.IMAGE_GENERATION, ModelTypeUi.IMAGE_EDIT -> {
            val slot = modelType.toDomain()
            applyLocalImageAssignmentEligibility(assets, modelPacks).filter { asset ->
                val packId = asset.imageGenerationPackId ?: return@filter false
                val declaredAssignments = asset.configurations.flatMap { it.defaultAssignments }
                if (declaredAssignments.isNotEmpty()) {
                    slot.toAssignmentUi() in declaredAssignments
                } else {
                    slot in LocalImageGenerationModelRegistry.assignableSlotsForPackId(packId)
                }
            }
        }
        ModelTypeUi.DEFAULT,
        ModelTypeUi.MAIN,
        ModelTypeUi.DRAFT_ONE,
        ModelTypeUi.DRAFT_TWO,
        ModelTypeUi.FINAL_SYNTHESIS,
        -> assets.filter { it.imageGenerationPackId == null }
        else -> emptyList()
    }

/**
 * Hides diffusion assets whose pack is ineligible (e.g. insufficient RAM).
 * Blocking keys off the pack identity resolved by the mapper (descriptor or
 * catalog config id), so a diffusion asset whose persisted SHA drifted from
 * the registry pin is still hidden (ENC-867).
 */
internal fun applyLocalImageAssignmentEligibility(
    assets: List<LocalModelAssetUi>,
    modelPacks: List<ModelPackUi>,
): List<LocalModelAssetUi> {
    if (modelPacks.isEmpty()) {
        return assets
    }
    val blockedPackIds = modelPacks.filter { !it.isEligible }.map { it.packId }.toSet()
    if (blockedPackIds.isEmpty()) {
        return assets
    }
    return assets.filter { asset -> asset.imageGenerationPackId !in blockedPackIds }
}
