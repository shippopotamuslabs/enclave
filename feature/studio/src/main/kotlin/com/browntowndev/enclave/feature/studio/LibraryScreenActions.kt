package com.browntowndev.enclave.feature.studio

internal fun libraryBackAction(
    state: LibraryScreenState,
    onNavigateBack: () -> Unit,
): () -> Unit = {
    handleLibraryBack(
        handleLibraryBackArgs =
            HandleLibraryBackArgs(
                selectedMediaItemIds = state.selectedMediaItemIds,
                selectedAlbumIds = state.selectedAlbumIds,
                selectedAlbumId = state.selectedAlbumId,
                onClearMediaSelection = { state.selectedMediaItemIds = emptySet() },
                onClearAlbumSelection = { state.selectedAlbumIds = emptySet() },
                onClearAlbum = { state.selectedAlbumId = null },
                onNavigateBack = onNavigateBack,
            ),
    )
}

internal fun libraryDeleteAction(state: LibraryScreenState): () -> Unit = {
    if (state.selectedAlbumIds.isNotEmpty()) {
        state.showDeleteAlbumsDialog = true
    } else {
        state.showDeleteDialog = true
    }
}

internal fun libraryAlbumClickAction(state: LibraryScreenState): (String) -> Unit = { albumId ->
    handleLibraryAlbumClick(
        selectedAlbumIds = state.selectedAlbumIds,
        albumId = albumId,
        openAlbum = { state.selectedAlbumId = it },
        selectionChange = { state.selectedAlbumIds = it },
    )
}

internal fun libraryAddAlbumConfirm(
    state: LibraryScreenState,
    onAddAlbum: (String) -> Unit,
): (String) -> Unit = { albumName ->
    onAddAlbum(albumName)
    state.isAddAlbumDialogOpen = false
}

internal fun libraryRenameAlbumConfirm(
    state: LibraryScreenState,
    derived: LibraryDerived,
    onRenameAlbum: (String, String) -> Unit,
): (String) -> Unit = { newName ->
    onRenameAlbum(derived.selectedAlbum?.id.orEmpty(), newName)
    state.isRenameAlbumDialogOpen = false
}

internal fun libraryMoveAction(
    state: LibraryScreenState,
    onMoveMedia: (Set<String>, String) -> Unit,
): (String) -> Unit = { targetAlbumId ->
    onMoveMedia(state.selectedMediaItemIds, targetAlbumId)
    state.selectedMediaItemIds = emptySet()
    state.showMoveBottomSheet = false
}

internal fun libraryDeleteMediaAction(
    state: LibraryScreenState,
    onDeleteMedia: (Set<String>) -> Unit,
): () -> Unit = {
    onDeleteMedia(state.selectedMediaItemIds)
    state.selectedMediaItemIds = emptySet()
    state.showDeleteDialog = false
}

internal fun libraryDeleteAlbumsAction(
    state: LibraryScreenState,
    onDeleteAlbums: (Set<String>) -> Unit,
): () -> Unit = {
    onDeleteAlbums(state.selectedAlbumIds)
    state.selectedAlbumIds = emptySet()
    state.showDeleteAlbumsDialog = false
}

/** Segment-switch action (ENC-1086): clears media and documents selection on switch. */
internal fun librarySegmentSelectAction(
    state: LibraryScreenState,
    currentSegment: LibrarySegmentUi,
    documentsController: LibraryDocumentsController?,
    onSelectSegment: (LibrarySegmentUi) -> Unit,
): (LibrarySegmentUi) -> Unit = { target: LibrarySegmentUi ->
    if (target != currentSegment) {
        state.clearSelection()
        documentsController?.clearSelection()
        onSelectSegment(target)
    }
}
