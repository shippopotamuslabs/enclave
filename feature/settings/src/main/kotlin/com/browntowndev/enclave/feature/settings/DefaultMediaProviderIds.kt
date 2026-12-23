package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.modelconfig.LocalModelPresenceRow
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.download.PackPresenceState
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendLabels
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

internal data class DefaultMediaProviderIds(
    val image: Set<MediaProviderId>,
    val video: Set<MediaProviderId>,
    val music: Set<MediaProviderId>,
)

internal fun refreshedSelectedLocalAsset(
    selected: LocalModelAssetUi?,
    localModels: List<LocalModelAssetUi>,
): LocalModelAssetUi? =
    selected?.let { current ->
        if (current.metadataId.isEmpty()) {
            current
        } else {
            localModels.find { it.metadataId == current.metadataId }?.let { refreshed ->
                current.copy(configurations = refreshed.configurations)
            } ?: current
        }
    }

internal fun refreshedSelectedApiAsset(
    selected: ApiModelAssetUi?,
    apiModels: List<ApiModelAssetUi>,
): ApiModelAssetUi? =
    selected?.let { current ->
        if (current.credentialsId.isEmpty()) {
            current
        } else {
            apiModels.find { it.credentialsId == current.credentialsId }?.let { refreshed ->
                current.copy(configurations = refreshed.configurations)
            } ?: current
        }
    }

internal fun <T> refreshedSelectedById(
    selected: T?,
    refreshed: List<T>,
    idOf: (T) -> String,
): T? {
    if (selected == null) return null
    if (idOf(selected).isEmpty()) return selected
    return refreshed.find { idOf(it) == idOf(selected) } ?: selected
}

internal fun defaultMediaProviderIds(
    defaultModels: List<DefaultModelAssignment>,
): DefaultMediaProviderIds =
    DefaultMediaProviderIds(
        image = defaultMediaProviderIdsFor(defaultModels, ModelType.IMAGE_GENERATION, ModelType.IMAGE_EDIT),
        video = defaultMediaProviderIdsFor(defaultModels, ModelType.VIDEO_GENERATION, ModelType.IMAGE_TO_VIDEO),
        music = defaultMediaProviderIdsFor(defaultModels, ModelType.MUSIC_GENERATION),
    )

private fun defaultMediaProviderIdsFor(
    defaultModels: List<DefaultModelAssignment>,
    vararg types: ModelType,
): Set<MediaProviderId> =
    defaultModels
        .filter { it.modelType in types }
        .mapNotNull { it.mediaProviderId }
        .toSet()

internal fun isDefaultMedia(
    asset: MediaProviderAsset,
    defaultProviderIds: DefaultMediaProviderIds,
): Boolean =
    when (asset.capability) {
        MediaCapability.IMAGE -> asset.id in defaultProviderIds.image
        MediaCapability.VIDEO -> asset.id in defaultProviderIds.video
        MediaCapability.MUSIC -> asset.id in defaultProviderIds.music
    }


/**
 * Utility pack members (VAE, text encoder) live only on the pack row. Diffusion stays in the flat
 * list so Model Configuration can assign local IMAGE_GENERATION.
 *
 * Match by [LocalModelMetadata.utilityType] (not file name): SDXL diffusion and utility share one
 * zip on disk.
 */

/**
 * Rewrites SD 1.5 "(NPU)" labels to "(CPU)" on devices whose SD 1.5 pathway is the MNN CPU
 * fallback. Names outside the SD 1.5 family pass through unchanged.
 */

internal fun LocalModelAssetUi.withSd15DeviceAwareLabels(sd15CpuFallbackActive: Boolean): LocalModelAssetUi {
    if (!sd15CpuFallbackActive || !isImageGenerationCapable) {
        return this
    }
    return copy(
        friendlyName = LocalImageGenerationBackendLabels.sd15DeviceAware(friendlyName, sd15CpuFallbackActive),
        configurations =
            configurations.map { config ->
                config.copy(
                    displayName =
                        LocalImageGenerationBackendLabels.sd15DeviceAware(
                            config.displayName,
                            sd15CpuFallbackActive,
                        ),
                )
            },
    )
}

/**
 * Overlays the on-disk presence dual-check (ENC-911): a model whose files are
 * not on disk renders as not downloaded even though its registry row and
 * presets exist. No row (legacy/test states) keeps the installed default.
 */

internal fun LocalModelAssetUi.withLocalModelPresence(
    presenceById: Map<com.browntowndev.enclave.domain.model.config.LocalModelId, LocalModelPresenceRow>,
): LocalModelAssetUi {
    val row =
        presenceById[
            com.browntowndev.enclave.domain.model.config
                .LocalModelId(metadataId),
        ] ?: return this
    return copy(
        isFilesPresent = row.presence != PackPresenceState.NEEDS_DOWNLOAD,
        hasFailedDownload = row.hasFailedDownload,
    )
}

internal fun DefaultModelAssignmentUi.withSd15DeviceAwareLabels(sd15CpuFallbackActive: Boolean): DefaultModelAssignmentUi {
    if (!sd15CpuFallbackActive || source != ModelSourceUi.ON_DEVICE) {
        return this
    }
    return copy(
        currentModelName = LocalImageGenerationBackendLabels.sd15DeviceAware(currentModelName, sd15CpuFallbackActive),
        presetName =
            presetName?.let {
                LocalImageGenerationBackendLabels.sd15DeviceAware(it, sd15CpuFallbackActive)
            },
    )
}

/**
 * Expiry label for a subscribed row, e.g. "Active until Nov 14, 2023". Formatted in the
 * assembler's presentation layer so the composable only renders strings.
 */

internal fun formatSubscriptionExpiry(expiryTimeMillis: Long): String {
    val date = Instant.ofEpochMilli(expiryTimeMillis).atZone(ZoneId.systemDefault()).toLocalDate()
    val formatted = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.US).format(date)
    return "Active until $formatted"
}
