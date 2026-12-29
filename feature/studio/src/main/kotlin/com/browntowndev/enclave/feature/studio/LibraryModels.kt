package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon
import com.browntowndev.enclave.core.ui.component.libraryPreviewBadgeLabelFor
import com.browntowndev.enclave.core.ui.component.libraryPreviewTileIconFor
import com.browntowndev.enclave.domain.model.library.LibraryItem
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
    /** Deep-linked document preview (ENC-1089); the interactive viewer lands in ENC-1088. */
    val detailPreview: LibraryDocumentPreviewUi? = null,
    /** Documents segment state (ENC-1086). */
    val documents: LibraryDocumentsUiState = LibraryDocumentsUiState(),
)

/** Static preview of one deep-linked Library document (ENC-1089). */
@Immutable
data class LibraryDocumentPreviewUi(
    val title: String,
    val previewUri: String?,
    val badgeLabel: String,
    val previewIcon: LibraryPreviewTileIcon,
    val excerpt: String?,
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

internal const val DEFAULT_ALBUM_NAME = "Default Album"

internal data class LibraryAlbumDraft(
    val id: String,
    val name: String,
)

internal fun buildLibraryAlbums(
    albums: List<LibraryAlbumDraft>,
    media: List<StudioMediaUi>,
    defaultAlbumId: String,
): List<LibraryAlbumUi> {
    val albumItems = mutableMapOf<String, MutableList<StudioMediaUi>>()
    albumItems[defaultAlbumId] = mutableListOf()
    albums.forEach { albumItems[it.id] = mutableListOf() }

    media.forEach { item ->
        val albumId = item.albumId ?: defaultAlbumId
        albumItems[albumId]?.add(item)
    }

    return listOf(
        LibraryAlbumUi(
            id = defaultAlbumId,
            name = DEFAULT_ALBUM_NAME,
            items = albumItems[defaultAlbumId] ?: emptyList(),
        ),
    ) +
        albums.map { album ->
            LibraryAlbumUi(
                id = album.id,
                name = album.name,
                items = albumItems[album.id] ?: emptyList(),
            )
        }
}

/** Maps a stored document to its static deep-link preview (ENC-1089). */
internal fun LibraryItem.toDocumentPreviewUi(): LibraryDocumentPreviewUi =
    LibraryDocumentPreviewUi(
        title = title,
        previewUri = previewUri,
        badgeLabel = libraryPreviewBadgeLabelFor(mimeType),
        previewIcon = libraryPreviewTileIconFor(mimeType),
        excerpt = extractedText,
    )
