package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.media.MediaPickerModel
import com.browntowndev.enclave.application.usecase.media.StudioCapablePresets
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.media.StudioModelOverride

/**
 * Builds the Studio picker rows (ENC-1315): local assets as before, non-Fal
 * preset rows as before, and Fal rows from [MediaPickerModel] — one row per
 * saved preset, or one synthetic row (id = selectionKey, flagged for
 * materialization) when the enabled Fal model has no preset row yet. The old
 * preset-only Fal enumeration is gone: Fal membership now comes solely from
 * the enabled-models picker source.
 */
internal fun StudioCapablePresets.toPickerUi(falModels: List<MediaPickerModel>): StudioCapablePresetsUi =
    StudioCapablePresetsUi(
        localAssets =
            localAssets.flatMap { asset ->
                val displayLabel =
                    asset.metadata.displayName.takeIf { it.isNotBlank() }
                        ?: asset.configurations.firstOrNull()?.displayName.orEmpty()
                asset.configurations.map { config ->
                    StudioModelOptionUi(
                        id = config.id.value,
                        title = displayLabel,
                        subtitle = "On-device",
                        kind = StudioOverrideKind.LOCAL,
                        displayName = displayLabel,
                    )
                }
            },
        apiAssets = emptyList(),
        mediaAssets =
            mediaAssets.filter { it.provider != ApiProvider.FAL }.map { provider ->
                StudioModelOptionUi(
                    id = provider.id.value,
                    title = provider.displayName,
                    subtitle = provider.capability.displayName,
                    kind = StudioOverrideKind.MEDIA_PROVIDER,
                    displayName = provider.displayName,
                )
            } + falModels.flatMap { model ->
                val falFields =
                    StudioModelOptionUi(
                        id = "",
                        title = model.displayName,
                        subtitle = if (model.credentialAlias.isBlank()) "Enclave Cloud" else "BYOK",
                        kind = StudioOverrideKind.MEDIA_PROVIDER,
                        displayName = model.displayName,
                        falModelId = model.modelId,
                        falCredentialAlias = model.credentialAlias,
                        falTasks = model.tasks.joinToString(",") { it.name },
                        requiresMaterialization = model.presetAssetIds.isEmpty(),
                    )
                if (model.presetAssetIds.isEmpty()) {
                    listOf(falFields.copy(id = model.selectionKey))
                } else {
                    model.presetAssetIds.map { falFields.copy(id = it.value) }
                }
            },
    )

internal fun StudioCapablePresets.toPickerUi(): StudioCapablePresetsUi = toPickerUi(emptyList())

/**
 * The preset row a synthetic Fal picker selection materializes on select
 * (ENC-1315). Generation resolves providers by preset id
 * ([com.browntowndev.enclave.application.usecase.media.ResolveAssignedMediaProviderUseCase]
 * and the image/video port impls load the row by id), so a preset-free Fal
 * model needs this row before it can generate. The credential alias is
 * blank for Enclave Cloud rows, which routes generation through the proxy
 * branch in the Fal adapters; `vaulted:<id>` rows keep the user's key.
 */
internal fun StudioModelOptionUi.toMaterializedAsset(capability: MediaCapability): MediaProviderAsset =
    MediaProviderAsset(
        id = MediaProviderId("studio-fal-picker:$id"),
        displayName = displayName,
        provider = ApiProvider.FAL,
        capability = capability,
        modelName = falModelId,
        credentialAlias = falCredentialAlias,
        tasks =
            falTasks.split(",").mapNotNull { name ->
                name.takeIf { it.isNotBlank() }?.let { runCatching { MediaTask.valueOf(it) }.getOrNull() }
            }.toSet(),
    )

internal fun StudioModelOverride.optionId(): String =
    when (this) {
        is StudioModelOverride.Local -> configId.value
        is StudioModelOverride.Api -> configId.value
        is StudioModelOverride.MediaProvider -> providerId.value
    }

internal fun StudioModelOptionUi.toDomainOverride(): StudioModelOverride =
    when (kind) {
        StudioOverrideKind.LOCAL ->
            StudioModelOverride.Local(
                configId = com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId(id),
                displayName = displayName,
            )
        StudioOverrideKind.API ->
            StudioModelOverride.Api(
                configId = com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId(id),
                displayName = displayName,
            )
        StudioOverrideKind.MEDIA_PROVIDER ->
            StudioModelOverride.MediaProvider(
                providerId = com.browntowndev.enclave.domain.model.config.MediaProviderId(id),
                displayName = displayName,
            )
    }
