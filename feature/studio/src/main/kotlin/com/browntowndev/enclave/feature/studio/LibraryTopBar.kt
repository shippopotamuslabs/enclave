package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

internal data class LibraryTopBarFlags(
    val selectionCount: Int,
    val showRenameAlbumIcon: Boolean,
    val showDeleteIcon: Boolean,
)

internal data class LibraryTopBarArgs(
    val title: String,
    val selectedItemCount: Int,
    val selectedMediaItemCount: Int,
    val showAddAlbumIcon: Boolean,
    val showRenameAlbumIcon: Boolean,
    val showDeleteIcon: Boolean,
    val onBackClick: () -> Unit,
    val onClearSelectionClick: () -> Unit,
    val onAddAlbumClick: () -> Unit,
    val onRenameClick: () -> Unit,
    val onShareClick: () -> Unit,
    val onMoveClick: () -> Unit,
    val onDeleteClick: () -> Unit,
)

internal data class LibraryScreenTopBarArgs(
    val state: LibraryScreenState,
    val derived: LibraryDerived,
    val uiState: LibraryUiState,
    val documentsController: LibraryDocumentsController?,
    val onBackClick: () -> Unit,
    val onShareMedia: (Set<String>) -> Unit,
)

@Composable
internal fun LibraryScreenTopBar(args: LibraryScreenTopBarArgs) {
    LibraryTopBar(
        libraryTopBarArgs =
            LibraryTopBarArgs(
                title = args.derived.selectedAlbum?.name ?: "Library",
                selectedItemCount = args.derived.topBarFlags.selectionCount,
                selectedMediaItemCount = args.state.selectedMediaItemIds.size,
                showAddAlbumIcon =
                    args.uiState.selectedSegment == LibrarySegmentUi.MEDIA && args.derived.selectedAlbum == null,
                showRenameAlbumIcon = args.derived.topBarFlags.showRenameAlbumIcon,
                showDeleteIcon = args.derived.topBarFlags.showDeleteIcon,
                onBackClick =
                    documentsBackAction(
                        controller = args.documentsController,
                        documents = args.uiState.documents,
                        fallback = libraryBackAction(args.state, args.onBackClick),
                    ),
                onClearSelectionClick = args.state::clearSelection,
                onAddAlbumClick = { args.state.isAddAlbumDialogOpen = true },
                onRenameClick = { args.state.isRenameAlbumDialogOpen = true },
                onShareClick = { args.onShareMedia(args.state.selectedMediaItemIds) },
                onMoveClick = { args.state.showMoveBottomSheet = true },
                onDeleteClick = libraryDeleteAction(args.state),
            ),
    )
}

@Composable
internal fun LibraryTopBar(
    libraryTopBarArgs: LibraryTopBarArgs,
    modifier: Modifier = Modifier,
) {
    EnclaveAppBarChrome(modifier = modifier) {
        LibraryTopBarLeading(
            selectedItemCount = libraryTopBarArgs.selectedItemCount,
            onClearSelectionClick = libraryTopBarArgs.onClearSelectionClick,
            onBackClick = libraryTopBarArgs.onBackClick,
        )
        LibraryTopBarTitle(selectedItemCount = libraryTopBarArgs.selectedItemCount, title = libraryTopBarArgs.title)
        if (libraryTopBarArgs.selectedItemCount > 0) {
            LibraryTopBarSelectionActions(
                selectedMediaItemCount = libraryTopBarArgs.selectedMediaItemCount,
                showDeleteIcon = libraryTopBarArgs.showDeleteIcon,
                onShareClick = libraryTopBarArgs.onShareClick,
                onMoveClick = libraryTopBarArgs.onMoveClick,
                onDeleteClick = libraryTopBarArgs.onDeleteClick,
            )
        } else {
            LibraryTopBarDefaultActions(
                showRenameAlbumIcon = libraryTopBarArgs.showRenameAlbumIcon,
                showAddAlbumIcon = libraryTopBarArgs.showAddAlbumIcon,
                onRenameClick = libraryTopBarArgs.onRenameClick,
                onAddAlbumClick = libraryTopBarArgs.onAddAlbumClick,
            )
        }
    }
}

@Composable
private fun LibraryTopBarLeading(
    selectedItemCount: Int,
    onClearSelectionClick: () -> Unit,
    onBackClick: () -> Unit,
) {
    if (selectedItemCount > 0) {
        EnclaveIconButton(
            onClick = onClearSelectionClick,
            icon = Icons.Default.Close,
            contentDescription = "Clear selection",
        )
    } else {
        EnclaveIconButton(
            onClick = onBackClick,
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Back",
        )
    }
}

@Composable
private fun RowScope.LibraryTopBarTitle(
    selectedItemCount: Int,
    title: String,
) {
    Box(
        modifier = Modifier.weight(1f),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (selectedItemCount > 0) "$selectedItemCount Selected" else title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = EnclaveThemeAccessor.spec.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
    }
}

@Composable
private fun LibraryTopBarSelectionActions(
    selectedMediaItemCount: Int,
    showDeleteIcon: Boolean,
    onShareClick: () -> Unit,
    onMoveClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
        if (selectedMediaItemCount > 0) {
            EnclaveIconButton(
                onClick = onShareClick,
                icon = Icons.Default.Share,
                contentDescription = "Share",
            )
        }
        EnclaveIconButton(
            onClick = onMoveClick,
            icon = Icons.AutoMirrored.Filled.DriveFileMove,
            contentDescription = "Move",
        )
        if (showDeleteIcon) {
            EnclaveIconButton(
                onClick = onDeleteClick,
                icon = Icons.Default.Delete,
                contentDescription = "Delete",
            )
        }
    }
}

@Composable
private fun LibraryTopBarDefaultActions(
    showRenameAlbumIcon: Boolean,
    showAddAlbumIcon: Boolean,
    onRenameClick: () -> Unit,
    onAddAlbumClick: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
        if (showRenameAlbumIcon) {
            EnclaveIconButton(
                onClick = onRenameClick,
                icon = Icons.Default.Edit,
                contentDescription = "Rename album",
            )
        }
        if (showAddAlbumIcon) {
            EnclaveIconButton(
                onClick = onAddAlbumClick,
                icon = Icons.Default.Add,
                contentDescription = "Add album",
            )
        }
    }
}
