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
import androidx.compose.material.icons.filled.MoreVert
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
import com.browntowndev.enclave.core.ui.component.LibraryDocumentListRow
import com.browntowndev.enclave.core.ui.component.LibraryDocumentListRowState
import com.browntowndev.enclave.core.ui.component.LibraryPinBadge
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTile
import com.browntowndev.enclave.core.ui.component.LibrarySelectedCheckBadge
import com.browntowndev.enclave.core.ui.component.LibrarySquarePreviewCard
import com.browntowndev.enclave.core.ui.component.LibrarySquarePreviewCardState
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Documents grid card (ENC-1086): shared square card plus pin/selection badges and overflow menu. */
@Composable
internal fun DocumentGridCard(
    item: LibraryDocumentUi,
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    cardActions: LibraryDocumentCardActions,
) {
    val selected = item.id in state.selectedIds
    Box {
        LibrarySquarePreviewCard(
            state = item.toSquareState(),
            onClick = {
                if (state.isSelectionMode) callbacks.onToggleSelected(item.id) else cardActions.onTap(item)
            },
        )
        GridCardBadges(item = item, selected = selected)
        if (!state.isSelectionMode) {
            DocumentOverflowButton(
                item = item,
                callbacks = callbacks,
                cardActions = cardActions,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = -ShippopotamusSpacing.s8, y = ShippopotamusSpacing.s8),
            )
        }
    }
}

/** Overflow button (ENC-1489): MoreVert on a translucent scrim, anchors the item menu. */
@Composable
private fun DocumentOverflowButton(
    item: LibraryDocumentUi,
    callbacks: LibraryDocumentsCallbacks,
    cardActions: LibraryDocumentCardActions,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(item.id) { mutableStateOf(false) }
    Box(modifier = modifier) {
        Box(
            modifier =
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(EnclaveThemeAccessor.colors.surfaceBase.copy(alpha = 0.85f)),
            contentAlignment = Alignment.Center,
        ) {
            EnclaveIconButton(
                onClick = { expanded = true },
                icon = Icons.Default.MoreVert,
                contentDescription = "More actions for " + item.title,
                size = 40.dp,
                iconTint = EnclaveThemeAccessor.colors.textPrimary,
            )
        }
        DocumentItemMenu(
            item = item,
            expanded = expanded,
            onDismiss = { expanded = false },
            callbacks = callbacks,
            cardActions = cardActions,
        )
    }
}

@Composable
private fun DocumentItemMenu(
    item: LibraryDocumentUi,
    expanded: Boolean,
    onDismiss: () -> Unit,
    callbacks: LibraryDocumentsCallbacks,
    cardActions: LibraryDocumentCardActions,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.enclaveMenuSurface(),
    ) {
        DropdownMenuItem(
            leadingIcon = { Icon(imageVector = Icons.Default.PushPin, contentDescription = null) },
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
                cardActions.onMoveRequested(item)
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
        EnclaveDivider()
        DropdownMenuItem(
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                    tint = EnclaveThemeAccessor.colors.error,
                )
            },
            text = { Text(text = "Delete", color = EnclaveThemeAccessor.colors.error) },
            onClick = {
                cardActions.onDeleteRequested(listOf(item.id))
                onDismiss()
            },
        )
    }
}

/** Documents list row (ENC-1086): delegates to the shared list row (ENC-1095). */
@Composable
internal fun DocumentListRow(
    item: LibraryDocumentUi,
    state: LibraryDocumentsUiState,
    callbacks: LibraryDocumentsCallbacks,
    cardActions: LibraryDocumentCardActions,
) {
    val selected = item.id in state.selectedIds
    LibraryDocumentListRow(
        state = item.toListRowState(selected),
        onClick = {
            if (state.isSelectionMode) callbacks.onToggleSelected(item.id) else cardActions.onTap(item)
        },
        trailing = {
            if (!state.isSelectionMode) {
                DocumentOverflowButton(item = item, callbacks = callbacks, cardActions = cardActions)
            }
        },
    )
}

private fun LibraryDocumentUi.toListRowState(selected: Boolean): LibraryDocumentListRowState =
    LibraryDocumentListRowState(
        title = title,
        metaLine = metaLine,
        previewUri = previewUri,
        badgeLabel = badgeLabel,
        tileIcon = tileIcon,
        excerpt = excerpt,
        contentScale = contentScale,
        textFamily = com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy.textFamilyForMimeType(mimeType),
        showPinBadge = pinnedInLibrary,
        isInteractiveHtml = isInteractiveHtml,
        selected = selected,
    )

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
        textFamily = com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy.textFamilyForMimeType(mimeType),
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
        LibrarySelectedCheckBadge(
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-ShippopotamusSpacing.s8), y = ShippopotamusSpacing.s8),
        )
    }
    if (item.pinnedInLibrary) {
        LibraryPinBadge(
            modifier =
                Modifier
                    .align(Alignment.TopStart)
                    .offset(x = ShippopotamusSpacing.s8, y = ShippopotamusSpacing.s8),
        )
    }
}
