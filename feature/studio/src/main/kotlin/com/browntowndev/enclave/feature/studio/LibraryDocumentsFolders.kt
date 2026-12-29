package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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

/** Folder card at the segment root (ENC-1086): 72dp, glyph tile, name, count. */
@Composable
internal fun FoldersGrid(
    folders: List<LibraryFolderUi>,
    callbacks: LibraryDocumentsCallbacks,
    onRenameFolderClick: (LibraryFolderUi) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12)) {
        folders.chunked(2).forEach { rowFolders ->
            Row(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12)) {
                rowFolders.forEach { folder ->
                    Box(modifier = Modifier.weight(1f)) {
                        FolderCard(folder = folder, callbacks = callbacks, onRenameFolderClick = onRenameFolderClick)
                    }
                }
                if (rowFolders.size == 1) Box(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FolderCard(
    folder: LibraryFolderUi,
    callbacks: LibraryDocumentsCallbacks,
    onRenameFolderClick: (LibraryFolderUi) -> Unit,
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
                    onClick = { callbacks.onFolderSelected(folder.id) },
                    onLongClick = { menuOpen = true },
                ).padding(horizontal = ShippopotamusSpacing.s12),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier =
                    Modifier
                        .size(40.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(EnclaveThemeAccessor.shapes.mediumCorner))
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style =
                        EnclaveThemeAccessor.spec.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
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
        FolderCardMenu(
            folder = folder,
            expanded = menuOpen,
            onDismiss = { menuOpen = false },
            callbacks = callbacks,
            onRenameFolderClick = onRenameFolderClick,
        )
    }
}

@Composable
private fun FolderCardMenu(
    folder: LibraryFolderUi,
    expanded: Boolean,
    onDismiss: () -> Unit,
    callbacks: LibraryDocumentsCallbacks,
    onRenameFolderClick: (LibraryFolderUi) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(text = "Rename") },
            onClick = {
                onRenameFolderClick(folder)
                onDismiss()
            },
        )
        DropdownMenuItem(
            text = { Text(text = "Delete folder") },
            onClick = {
                callbacks.onDeleteFolder(folder.id)
                onDismiss()
            },
        )
    }
}
