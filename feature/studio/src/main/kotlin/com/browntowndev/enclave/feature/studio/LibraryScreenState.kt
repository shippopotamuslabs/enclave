package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable

internal data class LibraryScreenStateHolders(
    val isAddAlbumDialogOpen: MutableState<Boolean>,
    val isRenameAlbumDialogOpen: MutableState<Boolean>,
    val selectedAlbumId: MutableState<String?>,
    val selectedAlbumIds: MutableState<Set<String>>,
    val selectedMediaItemIds: MutableState<Set<String>>,
    val showMoveBottomSheet: MutableState<Boolean>,
    val showDeleteDialog: MutableState<Boolean>,
    val showDeleteAlbumsDialog: MutableState<Boolean>,
)

internal class LibraryScreenState(
    holders: LibraryScreenStateHolders,
) {
    var isAddAlbumDialogOpen by holders.isAddAlbumDialogOpen
    var isRenameAlbumDialogOpen by holders.isRenameAlbumDialogOpen
    var selectedAlbumId by holders.selectedAlbumId
    var selectedAlbumIds by holders.selectedAlbumIds
    var selectedMediaItemIds by holders.selectedMediaItemIds
    var showMoveBottomSheet by holders.showMoveBottomSheet
    var showDeleteDialog by holders.showDeleteDialog
    var showDeleteAlbumsDialog by holders.showDeleteAlbumsDialog

    fun clearSelection() {
        selectedMediaItemIds = emptySet()
        selectedAlbumIds = emptySet()
    }

    fun toggleAlbumSelection(albumId: String) {
        selectedAlbumIds = selectedAlbumIds.toggledMembership(albumId)
    }

    fun toggleMediaSelection(itemId: String) {
        selectedMediaItemIds = selectedMediaItemIds.toggledMembership(itemId)
    }
}

@Composable
internal fun rememberLibraryScreenState(): LibraryScreenState =
    LibraryScreenState(
        holders =
            LibraryScreenStateHolders(
                isAddAlbumDialogOpen = rememberSaveable { mutableStateOf(false) },
                isRenameAlbumDialogOpen = rememberSaveable { mutableStateOf(false) },
                selectedAlbumId = rememberSaveable { mutableStateOf<String?>(null) },
                selectedAlbumIds = rememberSaveable { mutableStateOf(emptySet<String>()) },
                selectedMediaItemIds = rememberSaveable { mutableStateOf(emptySet<String>()) },
                showMoveBottomSheet = rememberSaveable { mutableStateOf(false) },
                showDeleteDialog = rememberSaveable { mutableStateOf(false) },
                showDeleteAlbumsDialog = rememberSaveable { mutableStateOf(false) },
            ),
    )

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

internal data class HandleLibraryBackArgs(
    val selectedMediaItemIds: Set<String>,
    val selectedAlbumIds: Set<String>,
    val selectedAlbumId: String?,
    val onClearMediaSelection: () -> Unit,
    val onClearAlbumSelection: () -> Unit,
    val onClearAlbum: () -> Unit,
    val onNavigateBack: () -> Unit,
)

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
