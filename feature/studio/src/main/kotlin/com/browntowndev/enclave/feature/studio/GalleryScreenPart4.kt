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
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveConfirmDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Suppress("LongParameterList")
@Composable
internal fun GalleryTopBar(
    title: String,
    selectedItemCount: Int,
    selectedMediaItemCount: Int,
    showAddAlbumIcon: Boolean,
    showRenameAlbumIcon: Boolean,
    showDeleteIcon: Boolean,
    onBackClick: () -> Unit,
    onClearSelectionClick: () -> Unit,
    onAddAlbumClick: () -> Unit,
    onRenameClick: () -> Unit,
    onShareClick: () -> Unit,
    onMoveClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveAppBarChrome(modifier = modifier) {
        GalleryTopBarLeading(
            selectedItemCount = selectedItemCount,
            onClearSelectionClick = onClearSelectionClick,
            onBackClick = onBackClick,
        )
        GalleryTopBarTitle(selectedItemCount = selectedItemCount, title = title)
        if (selectedItemCount > 0) {
            GalleryTopBarSelectionActions(
                selectedMediaItemCount = selectedMediaItemCount,
                showDeleteIcon = showDeleteIcon,
                onShareClick = onShareClick,
                onMoveClick = onMoveClick,
                onDeleteClick = onDeleteClick,
            )
        } else {
            GalleryTopBarDefaultActions(
                showRenameAlbumIcon = showRenameAlbumIcon,
                showAddAlbumIcon = showAddAlbumIcon,
                onRenameClick = onRenameClick,
                onAddAlbumClick = onAddAlbumClick,
            )
        }
    }
}

@Composable
private fun GalleryTopBarLeading(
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
private fun RowScope.GalleryTopBarTitle(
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
private fun GalleryTopBarSelectionActions(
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
private fun GalleryTopBarDefaultActions(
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
