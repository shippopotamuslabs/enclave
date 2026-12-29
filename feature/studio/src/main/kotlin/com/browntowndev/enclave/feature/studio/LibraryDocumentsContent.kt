package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Wires the segment callbacks to the controller and its mutations (ENC-1086). */
fun LibraryDocumentsController.toCallbacks(): LibraryDocumentsCallbacks {
    val mutations = mutations
    return LibraryDocumentsCallbacks().apply {
        onSortSelected = ::onSortSelected
        onLayoutToggled = ::onLayoutToggled
        onFolderSelected = ::onFolderSelected
        onCreateFolder = mutations::createFolder
        onRenameFolder = mutations::renameFolder
        onDeleteFolder = mutations::deleteFolder
        onTogglePin = { item -> mutations.togglePinned(item.id, !item.pinnedInLibrary) }
        onToggleSelected = ::toggleSelected
        onClearSelection = ::clearSelection
        onMoveSelected = mutations::moveSelected
        onDeleteSelected = mutations::deleteSelected
        onShareItems = mutations::shareItems
        onDeleteItems = mutations::deleteItems
        onDocumentClick = { item -> mutations.recordOpened(item.id) }
        onEnterSelection = ::enterSelectionMode
    }
}

/**
 * Documents segment content (ENC-1086): toolbar or selection bar, pinned
 * section, folders at root, then the item grid or list. Tap opens the item
 * through [LibraryDocumentsCallbacks.onDocumentClick] (the screen adds
 * navigation); long-press opens the item menu.
 */
@Composable
fun LibraryDocumentsContent(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    onDocumentClick: (LibraryDocumentUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showCreateFolder by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<LibraryFolderUi?>(null) }
    var showMovePicker by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxSize().background(EnclaveThemeAccessor.colors.surfaceBase)) {
        if (state.isSelectionMode) {
            SelectionBar(state = state, callbacks = callbacks, onMoveClick = { showMovePicker = true })
        } else {
            DocumentsToolbar(state = state, callbacks = callbacks)
        }
        when {
            state.isLoading -> DocumentsSkeleton()
            state.selectedFolderId == null && state.folders.isEmpty() && state.pinnedItems.isEmpty() && state.items.isEmpty() ->
                DocumentsEmptyState()
            state.selectedFolderId != null && state.items.isEmpty() -> DocumentsEmptyState(folderName = state.selectedFolderName)
            else ->
                DocumentsScrollable(
                    state = state,
                    callbacks = callbacks,
                    onDocumentClick = onDocumentClick,
                    onCreateFolderClick = { showCreateFolder = true },
                    onRenameFolderClick = { renameTarget = it },
                )
        }
    }
    if (showCreateFolder) {
        FolderNameDialog(
            title = "New folder",
            confirmLabel = "Create",
            onDismiss = { showCreateFolder = false },
            onConfirm = { name ->
                callbacks.onCreateFolder(name)
                showCreateFolder = false
            },
        )
    }
    renameTarget?.let { folder ->
        FolderNameDialog(
            title = "Rename folder",
            confirmLabel = "Rename",
            initialName = folder.name,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                callbacks.onRenameFolder(folder.id, name)
                renameTarget = null
            },
        )
    }
    if (showMovePicker) {
        MoveFolderPickerDialog(
            folders = state.folders,
            onDismiss = { showMovePicker = false },
            onFolderSelected = { folderId ->
                callbacks.onMoveSelected(folderId)
                showMovePicker = false
            },
        )
    }
}

@Composable
private fun DocumentsScrollable(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    onDocumentClick: (LibraryDocumentUi) -> Unit,
    onCreateFolderClick: () -> Unit,
    onRenameFolderClick: (LibraryFolderUi) -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ShippopotamusSpacing.s16),
    ) {
        if (state.selectedFolderId == null) {
            DocumentsRootSections(
                state = state,
                callbacks = callbacks,
                onDocumentClick = onDocumentClick,
                onCreateFolderClick = onCreateFolderClick,
                onRenameFolderClick = onRenameFolderClick,
            )
        } else {
            DocumentItemsGrid(state.items, state, callbacks, onDocumentClick)
        }
        Box(modifier = Modifier.height(ShippopotamusSpacing.s24))
    }
}

@Composable
private fun DocumentsRootSections(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    onDocumentClick: (LibraryDocumentUi) -> Unit,
    onCreateFolderClick: () -> Unit,
    onRenameFolderClick: (LibraryFolderUi) -> Unit,
) {
    Column {
        if (state.pinnedItems.isNotEmpty()) {
            DocumentsSectionHeader(title = "Pinned")
            DocumentItemsGrid(state.pinnedItems, state, callbacks, onDocumentClick)
        }
        if (state.folders.isNotEmpty()) {
            DocumentsSectionHeader(
                title = "Folders",
                    trailing = {
                        EnclaveTextButton(text = "New folder", onClick = onCreateFolderClick)
                    },
                )
                FoldersGrid(state.folders, callbacks, onRenameFolderClick)
            }
            if (state.items.isNotEmpty()) {
            DocumentsSectionHeader(title = if (state.pinnedItems.isEmpty() && state.folders.isEmpty()) "Documents" else "All documents")
            DocumentItemsGrid(state.items, state, callbacks, onDocumentClick)
        }
    }
}

@Composable
private fun DocumentsSectionHeader(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = ShippopotamusSpacing.s24, bottom = ShippopotamusSpacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = EnclaveThemeAccessor.spec.typography.titleSmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
private fun DocumentItemsGrid(
    items: List<LibraryDocumentUi>,
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    onDocumentClick: (LibraryDocumentUi) -> Unit,
) {
    if (state.layout == LibraryDocumentLayout.LIST) {
        Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12)) {
            items.forEach { item ->
                DocumentListRow(item = item, state = state, callbacks = callbacks, onDocumentClick = onDocumentClick)
            }
        }
    } else {
        // Plain rows inside the segment scroll: a lazy grid cannot nest in
        // the parent scroll column, and document counts stay modest.
        Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12)) {
            items.chunked(2).forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12)) {
                    rowItems.forEach { item ->
                        androidx.compose.runtime.key(item.id) {
                            Box(modifier = Modifier.weight(1f)) {
                                DocumentGridCard(item = item, state = state, callbacks = callbacks, onDocumentClick = onDocumentClick)
                            }
                        }
                    }
                    if (rowItems.size == 1) Box(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DocumentsToolbar(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
) {
    var sortMenuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = ShippopotamusSpacing.s16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            EnclaveTextButton(onClick = { sortMenuOpen = true }) {
                Text(text = state.sort.label, color = EnclaveThemeAccessor.colors.textMuted)
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = EnclaveThemeAccessor.colors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                LibraryDocumentSort.entries.forEach { sort ->
                    DropdownMenuItem(
                        text = { Text(text = sort.label) },
                        onClick = {
                            callbacks.onSortSelected(sort)
                            sortMenuOpen = false
                        },
                    )
                }
            }
        }
        if (state.selectedFolderId != null) {
            DocumentsFolderBack(state = state, callbacks = callbacks)
        }
        Box(modifier = Modifier.weight(1f))
        EnclaveIconButton(
            onClick = callbacks.onLayoutToggled,
            icon = if (state.layout == LibraryDocumentLayout.GRID) { Icons.AutoMirrored.Filled.List } else { Icons.Default.GridView },
            contentDescription = if (state.layout == LibraryDocumentLayout.GRID) "List view" else "Grid view",
            iconTint = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.size(48.dp),
        )
        EnclaveIconButton(
            onClick = callbacks.onEnterSelection,
            icon = Icons.Default.CheckCircle,
            contentDescription = "Select",
            iconTint = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.size(48.dp),
        )
    }
}

@Composable
private fun SelectionBar(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    onMoveClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(EnclaveThemeAccessor.colors.surfaceRaised)
                .height(48.dp)
                .padding(horizontal = ShippopotamusSpacing.s16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EnclaveIconButton(
            onClick = callbacks.onClearSelection,
            icon = Icons.Default.Close,
            contentDescription = "Close selection",
            iconTint = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.size(48.dp),
        )
        Text(
            text = "${state.selectedIds.size} selected",
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        EnclaveIconButton(
            onClick = onMoveClick,
            icon = Icons.AutoMirrored.Filled.DriveFileMove,
            contentDescription = "Move",
            iconTint = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.size(48.dp),
        )
        EnclaveIconButton(
            onClick = {
                val selected = (state.pinnedItems + state.items).filter { it.id in state.selectedIds }
                callbacks.onShareItems(selected)
            },
            icon = Icons.Default.Share,
            contentDescription = "Share",
            iconTint = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.size(48.dp),
        )
        EnclaveIconButton(
            onClick = callbacks.onDeleteSelected,
            icon = Icons.Default.Delete,
            contentDescription = "Delete",
            iconTint = EnclaveThemeAccessor.colors.error,
            modifier = Modifier.size(48.dp),
        )
    }
}

/**
 * Callback surface for the Documents segment (ENC-1086). Vars with no-op
 * defaults so previews set only the actions they wire.
 */
class LibraryDocumentsCallbacks {
    var onSortSelected: (LibraryDocumentSort) -> Unit = {}
    var onLayoutToggled: () -> Unit = {}
    var onFolderSelected: (String?) -> Unit = {}
    var onCreateFolder: (String) -> Unit = {}
    var onRenameFolder: (String, String) -> Unit = { _, _ -> }
    var onDeleteFolder: (String) -> Unit = {}
    var onTogglePin: (LibraryDocumentUi) -> Unit = {}
    var onToggleSelected: (String) -> Unit = {}
    var onClearSelection: () -> Unit = {}
    var onMoveSelected: (String?) -> Unit = {}
    var onDeleteSelected: () -> Unit = {}
    var onShareItems: (List<LibraryDocumentUi>) -> Unit = {}
    var onDeleteItems: (List<String>) -> Unit = {}
    var onDocumentClick: (LibraryDocumentUi) -> Unit = {}
    var onEnterSelection: () -> Unit = {}
}


@Composable
private fun DocumentsFolderBack(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
) {
    EnclaveTextButton(onClick = { callbacks.onFolderSelected(null) }) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.size(18.dp),
        )
        Text(text = "All documents", color = EnclaveThemeAccessor.colors.textPrimary)
    }
    Text(
        text = state.selectedFolderName ?: "",
        style = EnclaveThemeAccessor.spec.typography.titleSmall,
        color = EnclaveThemeAccessor.colors.textPrimary,
    )
}
