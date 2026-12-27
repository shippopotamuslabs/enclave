package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.core.ui.model.AlbumSelectionItem

@Immutable
enum class LibrarySegmentUi {
    MEDIA,
    DOCUMENTS,
}

@Immutable
data class LibraryUiState(
    val selectedSegment: LibrarySegmentUi = LibrarySegmentUi.MEDIA,
    val albums: List<LibraryAlbumUi> = emptyList(),
    val isLoading: Boolean = false,
    val hasImageToVideoModel: Boolean = false,
)

@Immutable
data class LibraryAlbumUi(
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
            coverMediaType = coverItems.firstOrNull()?.mediaType,
        )
}

internal data class LibraryAlbumDraft(
    val id: String,
    val name: String,
)
