package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.core.ui.model.AlbumSelectionItem
import com.browntowndev.enclave.domain.model.config.MediaCapability

@Immutable
data class GalleryUiState(
    val albums: List<GalleryAlbumUi> = emptyList(),
    val isLoading: Boolean = false,
    val hasImageToVideoModel: Boolean = false,
)

@Immutable
data class GalleryAlbumUi(
    val id: String,
    val name: String,
    val items: List<StudioMediaUi>,
) {
    val itemCount: Int = items.size
    val coverItems: List<StudioMediaUi> = items.take(4)

    fun toAlbumSelectionItem(): AlbumSelectionItem =
        AlbumSelectionItem(
            id = id,
            name = name,
            itemCount = itemCount,
            coverUri = coverItems.firstOrNull()?.localUri,
            coverMediaType = coverItems.firstOrNull()?.mediaType?.toAlbumMediaTypeUi(),
        )
}

internal data class GalleryAlbumDraft(
    val id: String,
    val name: String,
)

private fun MediaCapability.toAlbumMediaTypeUi(): AlbumMediaTypeUi =
    when (this) {
        MediaCapability.IMAGE -> AlbumMediaTypeUi.IMAGE
        MediaCapability.VIDEO -> AlbumMediaTypeUi.VIDEO
        MediaCapability.MUSIC -> AlbumMediaTypeUi.MUSIC
    }
