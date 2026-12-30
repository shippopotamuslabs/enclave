package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.media.MediaPickerModel
import com.browntowndev.enclave.application.usecase.media.MediaPickerModelSource
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import java.util.UUID

/**
 * Role-sheet wiring for the enabled media picker source (ENC-1315).
 * The three Fal media role sheets (Image Generation, Video Generation,
 * Image to Video) list every enabled model from
 * `ObserveEnabledMediaPickerModelsUseCase` instead of only saved preset
 * rows. Preset rows keep their identity and drill-in; a model with no
 * preset gets a synthetic row that materializes a preset row on assign.
 */
internal data class MediaRoleSpec(
    val capability: MediaCapability,
    val task: MediaTask,
)

/** Capability/task per role, matching the old preset-filter tasks. */
internal fun mediaRoleSpec(slot: ModelType?): MediaRoleSpec? =
    when (slot) {
        ModelType.IMAGE_GENERATION -> MediaRoleSpec(MediaCapability.IMAGE, MediaTask.TEXT_TO_IMAGE)
        ModelType.VIDEO_GENERATION -> MediaRoleSpec(MediaCapability.VIDEO, MediaTask.TEXT_TO_VIDEO)
        ModelType.IMAGE_TO_VIDEO -> MediaRoleSpec(MediaCapability.VIDEO, MediaTask.IMAGE_TO_VIDEO)
        else -> null
    }

/**
 * Selection key of the slot's current media assignment, for the picker
 * use case's current-assignment exemption. Blank alias means the
 * Provided branch; a vaulted alias means BYOK (ENC-1315 D2).
 */
internal fun currentMediaAssignmentKeys(
    slot: ModelType,
    defaultModels: List<DefaultModelAssignment>,
    mediaAssets: List<MediaProviderAsset>,
): Set<String> {
    val assignment =
        defaultModels.firstOrNull { it.modelType == slot } ?: return emptySet()
    val assetId = assignment.mediaProviderId ?: return emptySet()
    val asset = mediaAssets.firstOrNull { it.id == assetId } ?: return emptySet()
    val modelId = asset.modelName?.takeIf { it.isNotBlank() } ?: return emptySet()
    val alias = asset.credentialAlias.trim()
    val isByok = ByokVaultCredentialMarker.vaultCredentialIdFromAlias(alias) != null
    val source = if (isByok) MediaPickerModelSource.BYOK_FAL else MediaPickerModelSource.PROVIDED_FAL
    return setOf("$source:${if (isByok) alias else ""}:$modelId")
}

/** Prefix marking a synthetic picker row id (no preset row exists yet). */
internal const val MEDIA_PICKER_ID_PREFIX = "media-picker:"

/** Synthetic row id carrying the picker selection key for materialization. */
internal fun mediaPickerRowId(selectionKey: String): String = MEDIA_PICKER_ID_PREFIX + selectionKey

internal data class DecodedMediaPickerSelection(
    val source: MediaPickerModelSource,
    val credentialAlias: String,
    val modelId: String,
)

/** Inverse of [mediaPickerRowId]; null for preset row ids. */
internal fun decodeMediaPickerRowId(id: String): DecodedMediaPickerSelection? {
    if (!id.startsWith(MEDIA_PICKER_ID_PREFIX)) return null
    val key = id.removePrefix(MEDIA_PICKER_ID_PREFIX)
    val firstColon = key.indexOf(':')
    val lastColon = key.lastIndexOf(':')
    if (firstColon <= 0 || lastColon <= firstColon) return null
    val source = runCatching { MediaPickerModelSource.valueOf(key.substring(0, firstColon)) }.getOrNull() ?: return null
    return DecodedMediaPickerSelection(
        source = source,
        credentialAlias = key.substring(firstColon + 1, lastColon),
        modelId = key.substring(lastColon + 1),
    )
}

/** Deterministic preset id for one picker model, so re-assigning reuses the row. */
internal fun mediaPickerAssetId(selectionKey: String): MediaProviderId =
    MediaProviderId(UUID.nameUUIDFromBytes(selectionKey.toByteArray(Charsets.UTF_8)).toString())

/**
 * Maps picker rows to sheet rows. Preset-bearing models contribute their
 * saved preset rows (drill-in unchanged); models without presets
 * contribute one synthetic row. The current assignment is marked in its
 * label even when it has since been disabled.
 */
internal fun List<MediaPickerModel>.toMediaPickerAssets(
    existingAssets: List<MediaProviderAsset>,
): List<MediaProviderAssetUi> {
    val byId = existingAssets.associateBy { it.id }
    return flatMap { row ->
        if (row.presetAssetIds.isEmpty()) {
            listOf(row.toSyntheticAssetUi())
        } else {
            row.presetAssetIds.mapNotNull { presetId ->
                byId[presetId]?.toPresetAssetUi(isCurrentAssignment = row.isCurrentAssignment)
            }
        }
    }
}

private fun MediaPickerModel.toSyntheticAssetUi(): MediaProviderAssetUi =
    MediaProviderAssetUi(
        id = mediaPickerRowId(selectionKey),
        displayName = if (isCurrentAssignment) "$displayName (Current)" else displayName,
        provider = ApiProviderUi.FAL,
        capability = capability.toAssignmentUi(),
        tasks = tasks.map { it.toAssignmentUi() }.toSet(),
        modelName = modelId,
        credentialAlias = credentialAlias,
        useAsDefault = isCurrentAssignment,
    )

private fun MediaProviderAsset.toPresetAssetUi(isCurrentAssignment: Boolean): MediaProviderAssetUi =
    MediaProviderAssetUi(
        id = id.value,
        displayName = if (isCurrentAssignment) "$displayName (Current)" else displayName,
        provider = provider.toAssignmentUi(),
        capability = capability.toAssignmentUi(),
        tasks = tasks.map { it.toAssignmentUi() }.toSet(),
        modelName = modelName.orEmpty(),
        baseUrl = baseUrl,
        credentialAlias = credentialAlias,
        useAsDefault = isCurrentAssignment,
    )

/**
 * Resolves a picker selection to a persisted preset row. Preset ids pass
 * through unchanged. A synthetic id reuses the matching saved row when
 * one exists (same model and branch), else saves a new row through
 * [save] with the default parameters for the role task. Blank alias
 * stays blank for Provided; the vaulted alias rides for BYOK (D2).
 */
internal suspend fun materializeMediaPickerTarget(
    target: DefaultModelTarget.Media,
    slotTask: MediaTask,
    existingAssets: List<MediaProviderAsset>,
    save: suspend (MediaProviderAsset) -> MediaProviderId,
): DefaultModelTarget.Media {
    val decoded = decodeMediaPickerRowId(target.providerId.value) ?: return target
    val deterministicId = mediaPickerAssetId(target.providerId.value.removePrefix(MEDIA_PICKER_ID_PREFIX))
    val existing =
        existingAssets.firstOrNull { it.id == deterministicId }
            ?: existingAssets.firstOrNull { asset ->
                val alias = asset.credentialAlias.trim()
                // Provided rows store blank, or the repository media-<id> rewrite.
                val branchMatches =
                    if (decoded.credentialAlias.isBlank()) {
                        alias.isEmpty() || alias == "media-${deterministicId.value}"
                    } else {
                        alias == decoded.credentialAlias
                    }
                asset.provider == ApiProvider.FAL && asset.modelName == decoded.modelId && branchMatches
            }
    if (existing != null) return DefaultModelTarget.Media(existing.id)
    val savedId =
        save(
            MediaProviderAsset(
                id = deterministicId,
                displayName = decoded.modelId,
                provider = ApiProvider.FAL,
                capability = slotTask.kind,
                tasks = setOf(slotTask),
                modelName = decoded.modelId,
                credentialAlias = decoded.credentialAlias,
            ),
        )
    return DefaultModelTarget.Media(savedId)
}

