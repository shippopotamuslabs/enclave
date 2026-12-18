package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.domain.model.config.MediaCapability

internal fun StudioMediaUi.toAsset(): StudioMediaAsset =
    StudioMediaAsset(
        id = id,
        localUri = localUri,
        prompt = prompt,
        mediaType = mediaType.name,
        createdAt = createdAt,
        albumId = albumId,
    )

internal fun AlbumMediaTypeUi.toMediaCapability(): MediaCapability =
    when (this) {
        AlbumMediaTypeUi.IMAGE -> MediaCapability.IMAGE
        AlbumMediaTypeUi.VIDEO -> MediaCapability.VIDEO
        AlbumMediaTypeUi.MUSIC -> MediaCapability.MUSIC
    }

internal fun StudioMediaAsset.toMediaCapability(): MediaCapability =
    try {
        MediaCapability.valueOf(mediaType)
    } catch (_: Exception) {
        MediaCapability.IMAGE
    }

internal fun buildRehydratedAssets(
    rehydrateIds: List<String>,
    rehydrateUris: List<String>,
    rehydrateTypes: List<String>,
    rehydratePrompts: List<String>,
): List<StudioMediaAsset> {
    val baseTime = System.currentTimeMillis()
    return rehydrateUris.indices.mapNotNull { index ->
        val uri = rehydrateUris[index]
        val type = rehydrateTypes.getOrNull(index)
        val prompt = rehydratePrompts.getOrNull(index)
        val id = rehydrateIds.getOrNull(index) ?: "rehydrated_${baseTime}_$index"

        StudioMediaAsset(
            id = id,
            localUri = uri,
            prompt = prompt ?: "",
            mediaType = type ?: MediaCapability.IMAGE.name,
            createdAt = baseTime + index,
        )
    }
}
