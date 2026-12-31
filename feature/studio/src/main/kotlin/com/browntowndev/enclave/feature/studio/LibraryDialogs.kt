package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.dialog.AddAlbumDialog
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveConfirmDialog
import com.browntowndev.enclave.core.ui.component.dialog.RenameAlbumDialog
import com.browntowndev.enclave.core.ui.component.sheet.MoveToAlbumBottomSheet

internal data class LibraryDialogsSectionArgs(
    val state: LibraryScreenState,
    val derived: LibraryDerived,
    val albums: List<LibraryAlbumUi>,
    val onAddAlbum: (String) -> Unit,
    val onRenameAlbum: (String, String) -> Unit,
    val onMoveMedia: (Set<String>, String) -> Unit,
    val onDeleteMedia: (Set<String>) -> Unit,
    val onDeleteAlbums: (Set<String>) -> Unit,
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

internal data class LibraryAlbumDialogsArgs(
    val isAddAlbumDialogOpen: Boolean,
    val isRenameAlbumDialogOpen: Boolean,
    val selectedAlbum: LibraryAlbumUi?,
    val onDismissAddAlbum: () -> Unit,
    val onConfirmAddAlbum: (String) -> Unit,
    val onDismissRenameAlbum: () -> Unit,
    val onConfirmRenameAlbum: (String) -> Unit,
)

@Composable
internal fun LibraryAlbumDialogs(
    libraryAlbumDialogsArgs: LibraryAlbumDialogsArgs,
) {
    if (libraryAlbumDialogsArgs.isAddAlbumDialogOpen) {
        AddAlbumDialog(
            onDismiss = libraryAlbumDialogsArgs.onDismissAddAlbum,
            onConfirm = libraryAlbumDialogsArgs.onConfirmAddAlbum,
        )
    }

    if (libraryAlbumDialogsArgs.isRenameAlbumDialogOpen && libraryAlbumDialogsArgs.selectedAlbum != null) {
        RenameAlbumDialog(
            currentName = libraryAlbumDialogsArgs.selectedAlbum.name,
            onDismiss = libraryAlbumDialogsArgs.onDismissRenameAlbum,
            onConfirm = libraryAlbumDialogsArgs.onConfirmRenameAlbum,
        )
    }
}

internal data class LibraryMediaDialogsArgs(
    val albums: List<LibraryAlbumUi>,
    val selectedMediaItemIds: Set<String>,
    val selectedAlbumIds: Set<String>,
    val showMoveBottomSheet: Boolean,
    val showDeleteDialog: Boolean,
    val showDeleteAlbumsDialog: Boolean,
    val onDismissMove: () -> Unit,
    val onMoveToAlbum: (String) -> Unit,
    val onAddAlbum: (String) -> Unit,
    val onDismissDelete: () -> Unit,
    val onConfirmDelete: () -> Unit,
    val onDismissDeleteAlbums: () -> Unit,
    val onConfirmDeleteAlbums: () -> Unit,
)

@Composable
internal fun LibraryMediaDialogs(
    libraryMediaDialogsArgs: LibraryMediaDialogsArgs,
) {
    if (libraryMediaDialogsArgs.showMoveBottomSheet) {
        MoveToAlbumBottomSheet(
            albums = libraryMediaDialogsArgs.albums.map { it.toAlbumSelectionItem() },
            onDismiss = libraryMediaDialogsArgs.onDismissMove,
            onMoveToAlbum = libraryMediaDialogsArgs.onMoveToAlbum,
            onAddAlbum = libraryMediaDialogsArgs.onAddAlbum,
            title = "Move to Album",
        )
    }

    if (libraryMediaDialogsArgs.showDeleteDialog) {
        DeleteDialog(
            itemCount = libraryMediaDialogsArgs.selectedMediaItemIds.size,
            onDismiss = libraryMediaDialogsArgs.onDismissDelete,
            onConfirm = libraryMediaDialogsArgs.onConfirmDelete,
        )
    }

    if (libraryMediaDialogsArgs.showDeleteAlbumsDialog) {
        DeleteAlbumsDialog(
            itemCount = libraryMediaDialogsArgs.selectedAlbumIds.size,
            onDismiss = libraryMediaDialogsArgs.onDismissDeleteAlbums,
            onConfirm = libraryMediaDialogsArgs.onConfirmDeleteAlbums,
        )
    }
}

@Composable
internal fun DeleteDialog(
    itemCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveConfirmDialog(
        title = "Delete Media",
        message = "Are you sure you want to delete $itemCount selected items? This action cannot be undone.",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        modifier = modifier,
    )
}

@Composable
internal fun DeleteAlbumsDialog(
    itemCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveConfirmDialog(
        title = "Delete Albums",
        message = "Delete $itemCount album(s)? Media inside will be moved to the Default Album.",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        modifier = modifier,
    )
}
