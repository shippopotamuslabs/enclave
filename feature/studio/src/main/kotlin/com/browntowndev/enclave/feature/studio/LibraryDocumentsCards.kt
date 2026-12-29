@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Share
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
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTile
import com.browntowndev.enclave.core.ui.component.LibrarySquarePreviewCard
import com.browntowndev.enclave.core.ui.component.LibrarySquarePreviewCardState
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Documents grid card (ENC-1086): shared square card plus pin/selection badges and item menu. */
@Composable
internal fun DocumentGridCard(
    item: LibraryDocumentUi,
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    onDocumentClick: (LibraryDocumentUi) -> Unit,
) {
    var menuOpen by remember(item.id) { mutableStateOf(false) }
    val selected = item.id in state.selectedIds
    Box(
        modifier =
            Modifier.combinedClickable(
                onClick = {
                    if (state.isSelectionMode) callbacks.onToggleSelected(item.id) else onDocumentClick(item)
                },
                onLongClick = { if (!state.isSelectionMode) menuOpen = true },
            ),
    ) {
        LibrarySquarePreviewCard(
            state = item.toSquareState(),
            onClick = {
                if (state.isSelectionMode) callbacks.onToggleSelected(item.id) else onDocumentClick(item)
            },
        )
        GridCardBadges(item = item, selected = selected)
        DocumentItemMenu(
            item = item,
            expanded = menuOpen,
            onDismiss = { menuOpen = false },
            callbacks = callbacks,
        )
    }
}

@Composable
private fun DocumentItemMenu(
    item: LibraryDocumentUi,
    expanded: Boolean,
    onDismiss: () -> Unit,
    callbacks: LibraryDocumentsCallbacks,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(text = if (item.pinnedInLibrary) "Unpin" else "Pin to top") },
            onClick = {
                callbacks.onTogglePin(item)
                onDismiss()
            },
        )
        DropdownMenuItem(
            leadingIcon = {
                Icon(imageVector = Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null)
            },
            text = { Text(text = "Move to folder") },
            onClick = {
                callbacks.onToggleSelected(item.id)
                onDismiss()
            },
        )
        DropdownMenuItem(
            leadingIcon = { Icon(imageVector = Icons.Default.Share, contentDescription = null) },
            text = { Text(text = "Share") },
            onClick = {
                callbacks.onShareItems(listOf(item))
                onDismiss()
            },
        )
        DropdownMenuItem(
            leadingIcon = { Icon(imageVector = Icons.Default.Delete, contentDescription = null) },
            text = { Text(text = "Delete") },
            onClick = {
                callbacks.onDeleteItems(listOf(item.id))
                onDismiss()
            },
        )
    }
}

/** Documents list row (ENC-1086): 88dp card, 64dp square thumb, title and meta. */
@Composable
internal fun DocumentListRow(
    item: LibraryDocumentUi,
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    onDocumentClick: (LibraryDocumentUi) -> Unit,
) {
    var menuOpen by remember(item.id) { mutableStateOf(false) }
    val selected = item.id in state.selectedIds
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(88.dp)
                .clip(EnclaveThemeAccessor.shapes.panel)
                .background(EnclaveThemeAccessor.colors.surfaceRaised)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color =
                        if (selected) EnclaveThemeAccessor.colors.accent else EnclaveThemeAccessor.colors.borderSubtle,
                    shape = EnclaveThemeAccessor.shapes.panel,
                ).combinedClickable(
                    onClick = {
                        if (state.isSelectionMode) callbacks.onToggleSelected(item.id) else onDocumentClick(item)
                    },
                    onLongClick = { if (!state.isSelectionMode) menuOpen = true },
                ).padding(ShippopotamusSpacing.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LibraryPreviewTile(
            previewUri = item.previewUri,
            badgeLabel = item.badgeLabel,
            tileIcon = item.tileIcon,
            excerpt = null,
            contentScale = item.contentScale,
            modifier =
                Modifier
                    .size(64.dp)
                    .clip(EnclaveThemeAccessor.shapes.thumbnailCorner),
        )
        Spacer(modifier = Modifier.size(ShippopotamusSpacing.s12))
        DocumentListTexts(item = item, modifier = Modifier.weight(1f))
        if (selected) {
            SelectedCheckBadge(modifier = Modifier)
        }
        Box {
            DocumentItemMenu(
                item = item,
                expanded = menuOpen,
                onDismiss = { menuOpen = false },
                callbacks = callbacks,
            )
        }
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
internal fun DocumentsSkeleton() {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(ShippopotamusSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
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

private fun LibraryDocumentUi.toSquareState(): LibrarySquarePreviewCardState =
    LibrarySquarePreviewCardState(
        title = title,
        metaLine = metaLine,
        previewUri = previewUri,
        badgeLabel = badgeLabel,
        tileIcon = tileIcon,
        excerpt = excerpt,
        contentScale = contentScale,
        showInteractiveChip = isInteractiveHtml,
    )

@Composable
private fun androidx.compose.foundation.layout.BoxScope.GridCardBadges(
    item: LibraryDocumentUi,
    selected: Boolean,
) {
    if (selected) {
        Box(
            modifier =
                Modifier
                    .matchParentSize()
                    .border(2.dp, EnclaveThemeAccessor.colors.accent, EnclaveThemeAccessor.shapes.panel),
        )
        SelectedCheckBadge(modifier = Modifier.align(Alignment.TopEnd).offset(x = (-8).dp, y = 8.dp))
    } else if (item.pinnedInLibrary) {
        PinBadge(modifier = Modifier.align(Alignment.TopEnd).offset(x = (-8).dp, y = 8.dp))
    }
}

@Composable
private fun SelectedCheckBadge(modifier: Modifier) {
    Box(
        modifier =
            modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(EnclaveThemeAccessor.colors.accent),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.onAccent,
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun PinBadge(modifier: Modifier) {
    Box(
        modifier =
            modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(EnclaveThemeAccessor.colors.surfaceBase.copy(alpha = 0.85f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.PushPin,
            contentDescription = "Pinned",
            tint = EnclaveThemeAccessor.colors.accent,
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun DocumentListTexts(
    item: LibraryDocumentUi,
    modifier: Modifier,
) {
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (item.pinnedInLibrary) {
                Icon(
                    imageVector = Icons.Default.PushPin,
                    contentDescription = "Pinned",
                    tint = EnclaveThemeAccessor.colors.accent,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.size(ShippopotamusSpacing.s4))
            }
            Text(
                text = item.title,
                style = EnclaveThemeAccessor.spec.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = EnclaveThemeAccessor.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        Text(
            text = item.metaLine,
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

