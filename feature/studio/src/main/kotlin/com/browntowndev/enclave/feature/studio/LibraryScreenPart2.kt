package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi

private fun libraryDeleteAlbumsAction(
    state: LibraryScreenState,
    onDeleteAlbums: (Set<String>) -> Unit,
): () -> Unit = {
    onDeleteAlbums(state.selectedAlbumIds)
    state.selectedAlbumIds = emptySet()
    state.showDeleteAlbumsDialog = false
}

@Composable
internal fun rememberLibraryScreenState(): LibraryScreenState =
    LibraryScreenState(
        isAddAlbumDialogOpenState = rememberSaveable { mutableStateOf(false) },
        isRenameAlbumDialogOpenState = rememberSaveable { mutableStateOf(false) },
        selectedAlbumIdState = rememberSaveable { mutableStateOf<String?>(null) },
        selectedAlbumIdsState = rememberSaveable { mutableStateOf(emptySet<String>()) },
        selectedMediaItemIdsState = rememberSaveable { mutableStateOf(emptySet<String>()) },
        showMoveBottomSheetState = rememberSaveable { mutableStateOf(false) },
        showDeleteDialogState = rememberSaveable { mutableStateOf(false) },
        showDeleteAlbumsDialogState = rememberSaveable { mutableStateOf(false) },
    )

@Composable
internal fun LibraryDialogsSection(
    libraryDialogsSectionArgs: LibraryDialogsSectionArgs,
) {
    LibraryAlbumDialogs(
        libraryAlbumDialogsArgs =
            LibraryAlbumDialogsArgs(
                isAddAlbumDialogOpen = libraryDialogsSectionArgs.state.isAddAlbumDialogOpen,
                isRenameAlbumDialogOpen = libraryDialogsSectionArgs.state.isRenameAlbumDialogOpen,
                selectedAlbum = libraryDialogsSectionArgs.derived.selectedAlbum,
                onDismissAddAlbum = { libraryDialogsSectionArgs.state.isAddAlbumDialogOpen = false },
                onConfirmAddAlbum = libraryAddAlbumConfirm(libraryDialogsSectionArgs.state, libraryDialogsSectionArgs.onAddAlbum),
                onDismissRenameAlbum = { libraryDialogsSectionArgs.state.isRenameAlbumDialogOpen = false },
                onConfirmRenameAlbum =
                    libraryRenameAlbumConfirm(
                        libraryDialogsSectionArgs.state,
                        libraryDialogsSectionArgs.derived,
                        libraryDialogsSectionArgs.onRenameAlbum,
                    ),
            ),
    )
    LibraryMediaDialogs(
        libraryMediaDialogsArgs =
            LibraryMediaDialogsArgs(
                albums = libraryDialogsSectionArgs.albums,
                selectedMediaItemIds = libraryDialogsSectionArgs.state.selectedMediaItemIds,
                selectedAlbumIds = libraryDialogsSectionArgs.state.selectedAlbumIds,
                showMoveBottomSheet = libraryDialogsSectionArgs.state.showMoveBottomSheet,
                showDeleteDialog = libraryDialogsSectionArgs.state.showDeleteDialog,
                showDeleteAlbumsDialog = libraryDialogsSectionArgs.state.showDeleteAlbumsDialog,
                onDismissMove = { libraryDialogsSectionArgs.state.showMoveBottomSheet = false },
                onMoveToAlbum = libraryMoveAction(libraryDialogsSectionArgs.state, libraryDialogsSectionArgs.onMoveMedia),
                onAddAlbum = libraryDialogsSectionArgs.onAddAlbum,
                onDismissDelete = { libraryDialogsSectionArgs.state.showDeleteDialog = false },
                onConfirmDelete = libraryDeleteMediaAction(libraryDialogsSectionArgs.state, libraryDialogsSectionArgs.onDeleteMedia),
                onDismissDeleteAlbums = { libraryDialogsSectionArgs.state.showDeleteAlbumsDialog = false },
                onConfirmDeleteAlbums =
                    libraryDeleteAlbumsAction(
                        libraryDialogsSectionArgs.state,
                        libraryDialogsSectionArgs.onDeleteAlbums,
                    ),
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

internal fun selectedAlbumIdForRename(selectedAlbum: LibraryAlbumUi?): String? = selectedAlbum?.id

internal fun Set<String>.toggledMembership(itemId: String): Set<String> =
    if (itemId in this) this - itemId else this + itemId

internal fun handleLibraryAlbumClick(
    selectedAlbumIds: Set<String>,
    albumId: String,
    openAlbum: (String) -> Unit,
    selectionChange: (Set<String>) -> Unit,
) {
    if (selectedAlbumIds.isNotEmpty()) {
        selectionChange(selectedAlbumIds.toggledMembership(albumId))
    } else {
        openAlbum(albumId)
    }
}

internal fun handleLibraryBack(
    handleLibraryBackArgs: HandleLibraryBackArgs,
) {
    when {
        handleLibraryBackArgs.selectedMediaItemIds.isNotEmpty() -> handleLibraryBackArgs.onClearMediaSelection()
        handleLibraryBackArgs.selectedAlbumIds.isNotEmpty() -> handleLibraryBackArgs.onClearAlbumSelection()
        handleLibraryBackArgs.selectedAlbumId != null -> handleLibraryBackArgs.onClearAlbum()
        else -> handleLibraryBackArgs.onNavigateBack()
    }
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
