package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Share
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Folder rows at the segment root (ENC-1489): full-width 72dp rows, glyph tile, name, count, chevron. */
@Composable
internal fun FoldersList(
    folders: List<LibraryFolderUi>,
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    folderActions: LibraryDocumentFolderUiActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12)) {
        folders.forEach { folder ->
            FolderCard(
                folder = folder,
                state = state,
                callbacks = callbacks,
                folderActions = folderActions,
            )
        }
    }
}

@Composable
private fun FolderCard(
    folder: LibraryFolderUi,
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    folderActions: LibraryDocumentFolderUiActions,
) {
    var menuOpen by remember(folder.id) { mutableStateOf(false) }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(72.dp)
                .clip(EnclaveThemeAccessor.shapes.panel)
                .background(EnclaveThemeAccessor.colors.surfaceRaised)
                .border(1.dp, EnclaveThemeAccessor.colors.borderSubtle, EnclaveThemeAccessor.shapes.panel)
                .combinedClickable(
                    onClickLabel = "Open folder ${folder.name}",
                    onClick = { if (!state.isSelectionMode) callbacks.onFolderSelected(folder.id) },
                    onLongClick = { if (!state.isSelectionMode) menuOpen = true },
                ).padding(horizontal = ShippopotamusSpacing.s12),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier =
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(EnclaveThemeAccessor.shapes.mediumCorner))
                        .background(EnclaveThemeAccessor.colors.surfaceSunken),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = EnclaveThemeAccessor.colors.accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(modifier = Modifier.size(ShippopotamusSpacing.s12))
            FolderCardTexts(folder = folder, modifier = Modifier.weight(1f))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.size(24.dp),
            )
        }
        FolderCardMenu(
            folder = folder,
            expanded = menuOpen,
            onDismiss = { menuOpen = false },
            folderActions = folderActions,
        )
    }
}

@Composable
private fun FolderCardMenu(
    folder: LibraryFolderUi,
    expanded: Boolean,
    onDismiss: () -> Unit,
    folderActions: LibraryDocumentFolderUiActions,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.enclaveMenuSurface(),
    ) {
        DropdownMenuItem(
            leadingIcon = { Icon(imageVector = Icons.Default.Edit, contentDescription = null) },
            text = { Text(text = "Rename") },
            onClick = {
                folderActions.onRenameFolderClick(folder)
                onDismiss()
            },
        )
        DropdownMenuItem(
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                    tint = EnclaveThemeAccessor.colors.error,
                )
            },
            text = { Text(text = "Delete folder", color = EnclaveThemeAccessor.colors.error) },
            onClick = {
                folderActions.onDeleteRequested(folder)
                onDismiss()
            },
        )
    }
}

@Composable
private fun FolderCardTexts(
    folder: LibraryFolderUi,
    modifier: Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = folder.name,
            style = EnclaveThemeAccessor.spec.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (folder.itemCount == 1) "1 document" else "${folder.itemCount} documents",
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            maxLines = 1,
        )
    }
}

/** Empty segment state (ENC-1086): icon, title, one explaining line, no CTA. */
@Composable
internal fun DocumentsEmptyState(folderName: String? = null) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = ShippopotamusSpacing.s48, start = ShippopotamusSpacing.s32, end = ShippopotamusSpacing.s32),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Default.InsertDriveFile,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.size(64.dp),
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
        Text(
            text = if (folderName == null) "No documents yet" else "No documents in $folderName",
            style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        Text(
            text = "Documents the assistant creates land here.",
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

/** Loading skeleton in the final grid shape (ENC-1086), never a bare spinner. */
@Composable
internal fun DocumentsSkeleton(layout: LibraryDocumentLayout) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(ShippopotamusSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        if (layout == LibraryDocumentLayout.LIST) {
            repeat(4) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(88.dp)
                            .clip(EnclaveThemeAccessor.shapes.panel)
                            .background(EnclaveThemeAccessor.colors.surfaceSunken),
                )
            }
        } else {
            repeat(3) {
                Row(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12)) {
                    repeat(2) {
                        Box(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .height(232.dp)
                                    .clip(EnclaveThemeAccessor.shapes.panel)
                                    .background(EnclaveThemeAccessor.colors.surfaceSunken),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SelectionBar(
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    onMoveClick: () -> Unit,
    onDeleteClick: () -> Unit,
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
            enabled = state.selectedIds.isNotEmpty(),
            icon = Icons.AutoMirrored.Filled.DriveFileMove,
            contentDescription = "Move",
            iconTint = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.size(48.dp),
        )
        EnclaveIconButton(
            onClick = callbacks.onShareSelected,
            enabled = state.selectedIds.isNotEmpty(),
            icon = Icons.Default.Share,
            contentDescription = "Share",
            iconTint = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.size(48.dp),
        )
        EnclaveIconButton(
            onClick = onDeleteClick,
            enabled = state.selectedIds.isNotEmpty(),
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
