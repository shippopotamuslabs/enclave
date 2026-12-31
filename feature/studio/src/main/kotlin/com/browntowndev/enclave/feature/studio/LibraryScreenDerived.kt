package com.browntowndev.enclave.feature.studio

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi

internal class LibraryDerived(
    val selectedAlbum: LibraryAlbumUi?,
    val frames: Map<String, Bitmap?>,
    val isPreparingLibrary: Boolean,
    val topBarFlags: LibraryTopBarFlags,
)

internal data class VideoThumbnailCache(
    val frames: Map<String, Bitmap?> = emptyMap(),
    val isLoading: Boolean = true,
)

/** Screen state holder plus derived album state and the stale-album reset (ENC-1086 extraction). */
@Composable
internal fun rememberLibraryScreenEffects(uiState: LibraryUiState): Pair<LibraryScreenState, LibraryDerived> {
    val state = rememberLibraryScreenState()
    val derived =
        rememberLibraryDerived(
            uiState,
            state.selectedAlbumId,
            state.selectedAlbumIds,
            state.selectedMediaItemIds,
        )
    LaunchedEffect(uiState.isLoading, state.selectedAlbumId, derived.selectedAlbum) {
        if (!uiState.isLoading && state.selectedAlbumId != null && derived.selectedAlbum == null) {
            state.selectedAlbumId = null
        }
    }
    return state to derived
}

@Composable
internal fun rememberLibraryDerived(
    uiState: LibraryUiState,
    selectedAlbumId: String?,
    selectedAlbumIds: Set<String>,
    selectedMediaItemIds: Set<String>,
): LibraryDerived {
    val context = LocalContext.current
    val selectedAlbum = rememberSelectedLibraryAlbum(albums = uiState.albums, selectedAlbumId = selectedAlbumId)
    val videoItems = rememberLibraryVideoItems(albums = uiState.albums)
    val videoThumbnailCache = rememberLibraryVideoThumbnailCache(videoItems = videoItems, context = context)
    return LibraryDerived(
        selectedAlbum = selectedAlbum,
        frames = videoThumbnailCache.frames,
        isPreparingLibrary = uiState.isLoading || videoThumbnailCache.isLoading,
        topBarFlags =
            libraryTopBarFlags(
                selectedAlbumId = selectedAlbum?.id,
                selectedAlbumIds = selectedAlbumIds,
                selectedMediaItemIds = selectedMediaItemIds,
            ),
    )
}

@Composable
internal fun rememberSelectedLibraryAlbum(
    albums: List<LibraryAlbumUi>,
    selectedAlbumId: String?,
): LibraryAlbumUi? =
    remember(albums, selectedAlbumId) {
        albums.firstOrNull { album -> album.id == selectedAlbumId }
    }

@Composable
internal fun rememberLibraryVideoItems(albums: List<LibraryAlbumUi>): List<StudioMediaUi> =
    remember(albums) {
        albums
            .flatMap { album -> album.items }
            .filter { item -> item.mediaType == AlbumMediaTypeUi.VIDEO }
            .distinctBy { item -> item.id }
    }

internal fun libraryTopBarFlags(
    selectedAlbumId: String?,
    selectedAlbumIds: Set<String>,
    selectedMediaItemIds: Set<String>,
): LibraryTopBarFlags {
    val selectionCount = selectedMediaItemIds.size + selectedAlbumIds.size
    val isDefaultAlbumSelected = DEFAULT_GALLERY_ALBUM_ID in selectedAlbumIds
    return LibraryTopBarFlags(
        selectionCount = selectionCount,
        showRenameAlbumIcon =
            selectedAlbumId != null &&
                selectedAlbumId != DEFAULT_GALLERY_ALBUM_ID &&
                selectedMediaItemIds.isEmpty(),
        showDeleteIcon = selectionCount > 0 && !isDefaultAlbumSelected,
    )
}
