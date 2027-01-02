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

/** Card-level action surface threaded from the segment root (ENC-1086). */
internal class LibraryDocumentCardActions {
    var onTap: (LibraryDocumentUi) -> Unit = {}
    var onDeleteRequested: (List<String>) -> Unit = {}
    var onMoveRequested: (LibraryDocumentUi) -> Unit = {}
}

/** Folder-level action surface threaded from the segment root (ENC-1086). */
internal class LibraryDocumentFolderUiActions {
    var onCreateFolderClick: () -> Unit = {}
    var onRenameFolderClick: (LibraryFolderUi) -> Unit = {}
    var onDeleteRequested: (LibraryFolderUi) -> Unit = {}
}

/** Dialog visibility state for the segment root (ENC-1086). */
internal class DocumentsDialogState {
    var showCreateFolder by mutableStateOf(false)
    var renameTarget by mutableStateOf<LibraryFolderUi?>(null)
    var showMovePicker by mutableStateOf(false)
    var moveTargetIds by mutableStateOf<List<String>?>(null)
    var pendingDeleteIds by mutableStateOf<List<String>?>(null)
    var pendingFolderDelete by mutableStateOf<LibraryFolderUi?>(null)
}

/**
 * Documents segment content (ENC-1086): toolbar or selection bar, pinned
 * section, folders at root, then the item grid or list. Tap opens the item
 * through [LibraryDocumentsCallbacks.onDocumentClick] (the screen adds
 * navigation); the overflow button opens the item menu (ENC-1489).
 */
@Composable
internal fun LibraryDocumentsContent(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    onDocumentClick: (LibraryDocumentUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dialogs = remember { DocumentsDialogState() }
    val cardActions =
        remember(onDocumentClick, callbacks) {
            LibraryDocumentCardActions().apply {
                onTap = { item ->
                    callbacks.onDocumentClick(item)
                    onDocumentClick(item)
                }
                onDeleteRequested = { dialogs.pendingDeleteIds = it }
                onMoveRequested = { item ->
                    dialogs.moveTargetIds = listOf(item.id)
                    dialogs.showMovePicker = true
                }
            }
        }
    val folderActions =
        remember {
            LibraryDocumentFolderUiActions().apply {
                onCreateFolderClick = { dialogs.showCreateFolder = true }
                onRenameFolderClick = { dialogs.renameTarget = it }
                onDeleteRequested = { dialogs.pendingFolderDelete = it }
            }
        }
    Column(modifier = modifier.fillMaxSize().background(EnclaveThemeAccessor.colors.surfaceBase)) {
        if (state.isSelectionMode) {
            SelectionBar(
                state = state,
                callbacks = callbacks,
                onMoveClick = {
                    dialogs.moveTargetIds = null
                    dialogs.showMovePicker = true
                },
                onDeleteClick = { dialogs.pendingDeleteIds = state.selectedIds.toList() },
            )
        } else {
            DocumentsToolbar(state = state, callbacks = callbacks)
        }
        when {
            state.isLoading -> DocumentsSkeleton(layout = state.layout)
            state.selectedFolderId == null && state.folders.isEmpty() && state.pinnedItems.isEmpty() && state.items.isEmpty() ->
                DocumentsEmptyState()
            state.selectedFolderId != null && state.items.isEmpty() -> DocumentsEmptyState(folderName = state.selectedFolderName)
            else ->
                DocumentsScrollable(
                    state = state,
                    callbacks = callbacks,
                    cardActions = cardActions,
                    folderActions = folderActions,
                )
        }
    }
    DocumentsDialogsHost(state = state, callbacks = callbacks, dialogs = dialogs)
}

@Composable
private fun DocumentsDialogsHost(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    dialogs: DocumentsDialogState,
) {
    if (dialogs.showCreateFolder) {
        FolderNameDialog(
            title = "New folder",
            confirmLabel = "Create",
            onDismiss = { dialogs.showCreateFolder = false },
            onConfirm = { name ->
                callbacks.onCreateFolder(name)
                dialogs.showCreateFolder = false
            },
        )
    }
    dialogs.renameTarget?.let { folder ->
        FolderNameDialog(
            title = "Rename folder",
            confirmLabel = "Rename",
            initialName = folder.name,
            onDismiss = { dialogs.renameTarget = null },
            onConfirm = { name ->
                callbacks.onRenameFolder(folder.id, name)
                dialogs.renameTarget = null
            },
        )
    }
    if (dialogs.showMovePicker) {
        MoveFolderPickerDialog(
            folders = state.folders,
            onDismiss = { dialogs.showMovePicker = false },
            onFolderSelected = { folderId ->
                val targets = dialogs.moveTargetIds
                if (targets == null) {
                    callbacks.onMoveSelected(folderId)
                } else {
                    callbacks.onMoveItems(targets, folderId)
                }
                dialogs.moveTargetIds = null
                dialogs.showMovePicker = false
            },
        )
    }
    DocumentsDeleteDialogs(state = state, callbacks = callbacks, dialogs = dialogs)
}

@Composable
private fun DocumentsDeleteDialogs(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    dialogs: DocumentsDialogState,
) {
    dialogs.pendingDeleteIds?.let { ids ->
        ConfirmDeleteDialog(
            message =
                if (ids.size == 1) {
                    "Delete this document? This cannot be undone."
                } else {
                    "Delete ${ids.size} documents? This cannot be undone."
                },
            onDismiss = { dialogs.pendingDeleteIds = null },
            onConfirm = {
                if (ids == state.selectedIds.toList()) {
                    callbacks.onDeleteSelected()
                } else {
                    callbacks.onDeleteItems(ids)
                }
                dialogs.pendingDeleteIds = null
            },
        )
    }
    dialogs.pendingFolderDelete?.let { folder ->
        ConfirmDeleteDialog(
            message = "Delete folder \"${folder.name}\"? Documents inside stay in Documents.",
            onDismiss = { dialogs.pendingFolderDelete = null },
            onConfirm = {
                callbacks.onDeleteFolder(folder.id)
                dialogs.pendingFolderDelete = null
            },
        )
    }
}

@Composable
private fun DocumentsScrollable(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    cardActions: LibraryDocumentCardActions,
    folderActions: LibraryDocumentFolderUiActions,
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
                cardActions = cardActions,
                folderActions = folderActions,
            )
        } else {
            DocumentItemsGrid(
                items = state.items,
                state = state,
                callbacks = callbacks,
                cardActions = cardActions,
            )
        }
        Box(modifier = Modifier.height(ShippopotamusSpacing.s24))
    }
}

@Composable
private fun DocumentsRootSections(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    cardActions: LibraryDocumentCardActions,
    folderActions: LibraryDocumentFolderUiActions,
) {
    Column {
        if (state.pinnedItems.isNotEmpty()) {
            DocumentsSectionHeader(title = "Pinned")
            DocumentItemsGrid(
                items = state.pinnedItems,
                state = state,
                callbacks = callbacks,
                cardActions = cardActions,
            )
        }
        DocumentsFoldersSection(state = state, callbacks = callbacks, folderActions = folderActions)
        if (state.items.isNotEmpty()) {
            DocumentsSectionHeader(title = if (state.pinnedItems.isEmpty() && state.folders.isEmpty()) "Documents" else "All documents")
            DocumentItemsGrid(
                items = state.items,
                state = state,
                callbacks = callbacks,
                cardActions = cardActions,
            )
        }
    }
}

@Composable
private fun DocumentsFoldersSection(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    folderActions: LibraryDocumentFolderUiActions,
) {
    if (state.folders.isNotEmpty() || state.items.isNotEmpty()) {
        DocumentsSectionHeader(
            title = "Folders",
            trailing = {
                if (!state.isSelectionMode) {
                    EnclaveTextButton(text = "New folder", onClick = folderActions.onCreateFolderClick)
                }
            },
        )
        FoldersList(
            folders = state.folders,
            state = state,
            callbacks = callbacks,
            folderActions = folderActions,
        )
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
    cardActions: LibraryDocumentCardActions,
) {
    if (state.layout == LibraryDocumentLayout.LIST) {
        Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12)) {
            items.forEach { item ->
                DocumentListRow(
                    item = item,
                    state = state,
                    callbacks = callbacks,
                    cardActions = cardActions,
                )
            }
        }
    } else {
        // Plain rows inside the segment scroll: a lazy grid cannot nest in
        // the parent scroll column. Document counts are bounded by the
        // segment (one user's documents); revisit if counts grow large.
        Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12)) {
            items.chunked(2).forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12)) {
                    rowItems.forEach { item ->
                        androidx.compose.runtime.key(item.id) {
                            Box(modifier = Modifier.weight(1f)) {
                                DocumentGridCard(
                                    item = item,
                                    state = state,
                                    callbacks = callbacks,
                                    cardActions = cardActions,
                                )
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
        if (state.selectedFolderId == null) {
            Box(modifier = Modifier.weight(1f))
        }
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

internal class LibraryDocumentsCallbacks {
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
    var onMoveItems: (List<String>, String?) -> Unit = { _, _ -> }
    var onShareSelected: () -> Unit = {}
    var onDeleteSelected: () -> Unit = {}
    var onShareItems: (List<LibraryDocumentUi>) -> Unit = {}
    var onDeleteItems: (List<String>) -> Unit = {}
    var onDocumentClick: (LibraryDocumentUi) -> Unit = {}
    var onEnterSelection: () -> Unit = {}
}


@Composable
private fun androidx.compose.foundation.layout.RowScope.DocumentsFolderBack(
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
        maxLines = 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
    )
}
