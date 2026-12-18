package com.browntowndev.enclave.feature.studio

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.core.ui.component.dialog.AddAlbumDialog
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.dialog.RenameAlbumDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.sheet.MoveToAlbumBottomSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.core.ui.util.loadVideoFrame
import com.browntowndev.enclave.domain.model.config.MediaCapability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun GalleryRoute(
    onNavigateBack: () -> Unit,
    onNavigateToDetail: (String, String) -> Unit,
    viewModel: GalleryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    GalleryScreen(
        uiState = uiState,
        onBackClick = onNavigateBack,
        onMediaClick = onNavigateToDetail,
        onAddAlbum = viewModel::addAlbum,
        onRenameAlbum = viewModel::renameAlbum,
        onDeleteAlbums = viewModel::deleteAlbums,
        onShareMedia = viewModel::shareMedia,
        onMediaItemMeasured = viewModel::onMediaItemMeasured,
        onDeleteMedia = viewModel::deleteMedia,
        onMoveMedia = viewModel::moveMediaToAlbum,
    )
}

@Composable
fun GalleryScreen(
    uiState: GalleryUiState,
    onBackClick: () -> Unit,
    onMediaClick: (String, String) -> Unit,
    onAddAlbum: (String) -> Unit,
    onRenameAlbum: (String, String) -> Unit,
    onDeleteAlbums: (Set<String>) -> Unit,
    onShareMedia: (Set<String>) -> Unit,
    onMediaItemMeasured: (String, Float) -> Unit,
    onDeleteMedia: (Set<String>) -> Unit,
    onMoveMedia: (Set<String>, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var isAddAlbumDialogOpen by rememberSaveable { mutableStateOf(false) }
    var isRenameAlbumDialogOpen by rememberSaveable { mutableStateOf(false) }
    var selectedAlbumId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedAlbumIds by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var selectedMediaItemIds by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var showMoveBottomSheet by rememberSaveable { mutableStateOf(false) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var showDeleteAlbumsDialog by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    val selectedAlbum =
        remember(uiState.albums, selectedAlbumId) {
            uiState.albums.firstOrNull { album -> album.id == selectedAlbumId }
        }
    val videoItems =
        remember(uiState.albums) {
            uiState.albums
                .flatMap { album -> album.items }
                .filter { item -> item.mediaType == MediaCapability.VIDEO }
                .distinctBy { item -> item.id }
        }
    val videoThumbnailKey =
        remember(videoItems) {
            videoItems.joinToString(separator = "|") { item -> "${item.id}:${item.bestUri}" }
        }
    val videoThumbnailCache by produceState(
        // A gallery with no videos has no thumbnails to wait for: start
        // populated instead of flashing the skeleton for one frame (the
        // block below re-enters loading whenever the key gains videos).
        initialValue = VideoThumbnailCache(isLoading = videoItems.isNotEmpty()),
        key1 = videoThumbnailKey,
    ) {
        // Reset to loading state when the key changes to show placeholders while computing
        if (videoItems.isNotEmpty()) {
            value = VideoThumbnailCache(frames = value.frames, isLoading = true)
        }

        value =
            if (videoItems.isEmpty()) {
                VideoThumbnailCache(isLoading = false)
            } else {
                val frames =
                    withContext(Dispatchers.IO) {
                        videoItems.associate { item ->
                            item.id to
                                loadVideoFrame(
                                    localUri = item.bestUri?.toString() ?: "",
                                    context = context,
                                )
                        }
                    }
                VideoThumbnailCache(
                    frames = frames,
                    isLoading = false,
                )
            }
    }
    val isPreparingGallery = uiState.isLoading || videoThumbnailCache.isLoading

    // Overlay glass seam: see EnclaveTabScaffold KDoc; grids own chrome.top clearance.
    EnclaveTabScaffold(
        modifier = modifier,
        overlayTopBar = true,
        horizontalPadding = 0.dp,
        topBar = {
            val selectionCount = selectedMediaItemIds.size + selectedAlbumIds.size
            val isDefaultAlbumSelected = DEFAULT_GALLERY_ALBUM_ID in selectedAlbumIds
            GalleryTopBar(
                title = selectedAlbum?.name ?: "Gallery",
                selectedItemCount = selectionCount,
                selectedMediaItemCount = selectedMediaItemIds.size,
                showAddAlbumIcon = selectedAlbumId == null,
                showRenameAlbumIcon =
                    selectedAlbumId != null &&
                        selectedAlbumId != DEFAULT_GALLERY_ALBUM_ID &&
                        selectedMediaItemIds.isEmpty(),
                showDeleteIcon = selectionCount > 0 && !isDefaultAlbumSelected,
                onBackClick = {
                    if (selectedMediaItemIds.isNotEmpty()) {
                        selectedMediaItemIds = emptySet()
                    } else if (selectedAlbumIds.isNotEmpty()) {
                        selectedAlbumIds = emptySet()
                    } else if (selectedAlbumId != null) {
                        selectedAlbumId = null
                    } else {
                        onBackClick()
                    }
                },
                onClearSelectionClick = {
                    selectedMediaItemIds = emptySet()
                    selectedAlbumIds = emptySet()
                },
                onAddAlbumClick = { isAddAlbumDialogOpen = true },
                onRenameClick = { isRenameAlbumDialogOpen = true },
                onShareClick = { onShareMedia(selectedMediaItemIds) },
                onMoveClick = { showMoveBottomSheet = true },
                onDeleteClick = {
                    if (selectedAlbumIds.isNotEmpty()) {
                        showDeleteAlbumsDialog = true
                    } else {
                        showDeleteDialog = true
                    }
                },
            )
        },
    ) { chrome ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize(),
        ) {
            AnimatedContent(
                targetState = selectedAlbum,
                label = "album_transition",
                contentKey = { it?.id ?: "root" },
                transitionSpec = {
                    if (targetState != null) {
                        (
                            slideIntoContainer(
                                towards = AnimatedContentTransitionScope.SlideDirection.Up,
                                animationSpec = spring(dampingRatio = 0.8f, stiffness = 300f),
                            ) + fadeIn(tween(250))
                        ).togetherWith(
                            scaleOut(targetScale = 0.92f, animationSpec = tween(250)) + fadeOut(tween(250)),
                        )
                    } else {
                        (scaleIn(initialScale = 0.92f, animationSpec = tween(250)) + fadeIn(tween(250))).togetherWith(
                            slideOutOfContainer(
                                towards = AnimatedContentTransitionScope.SlideDirection.Down,
                                animationSpec = spring(dampingRatio = 0.8f, stiffness = 300f),
                            ) + fadeOut(tween(250)),
                        )
                    }
                },
            ) { targetAlbum ->
                if (isPreparingGallery && targetAlbum == null) {
                    AlbumSkeletonGrid(
                        topPadding = chrome.top,
                    )
                } else if (targetAlbum == null) {
                    AlbumGrid(
                        albums = uiState.albums,
                        selectedAlbumIds = selectedAlbumIds,
                        videoThumbnails = videoThumbnailCache.frames,
                        onAlbumClick = { albumId ->
                            if (selectedAlbumIds.isNotEmpty()) {
                                selectedAlbumIds =
                                    if (albumId in selectedAlbumIds) {
                                        selectedAlbumIds - albumId
                                    } else {
                                        selectedAlbumIds + albumId
                                    }
                            } else {
                                selectedAlbumId = albumId
                            }
                        },
                        onAlbumSelectionToggled = { albumId ->
                            selectedAlbumIds = if (albumId in selectedAlbumIds) selectedAlbumIds - albumId else selectedAlbumIds + albumId
                        },
                        topPadding = chrome.top,
                    )
                } else {
                    AlbumItemGrid(
                        album = targetAlbum,
                        selectedMediaItemIds = selectedMediaItemIds,
                        videoThumbnails = videoThumbnailCache.frames,
                        onMediaItemMeasured = onMediaItemMeasured,
                        onMediaItemClick = { itemId ->
                            onMediaClick(targetAlbum.id, itemId)
                        },
                        onMediaItemSelectionToggled = { itemId ->
                            selectedMediaItemIds =
                                if (itemId in selectedMediaItemIds) {
                                    selectedMediaItemIds - itemId
                                } else {
                                    selectedMediaItemIds + itemId
                                }
                        },
                        topPadding = chrome.top,
                    )
                }
            }
        }
    }

    if (isAddAlbumDialogOpen) {
        AddAlbumDialog(
            onDismiss = { isAddAlbumDialogOpen = false },
            onConfirm = { albumName ->
                onAddAlbum(albumName)
                isAddAlbumDialogOpen = false
            },
        )
    }

    if (isRenameAlbumDialogOpen && selectedAlbum != null) {
        RenameAlbumDialog(
            currentName = selectedAlbum.name,
            onDismiss = { isRenameAlbumDialogOpen = false },
            onConfirm = { newName ->
                onRenameAlbum(selectedAlbum.id, newName)
                isRenameAlbumDialogOpen = false
            },
        )
    }

    if (showMoveBottomSheet) {
        MoveToAlbumBottomSheet(
            albums = uiState.albums.map { it.toAlbumSelectionItem() },
            onDismiss = { showMoveBottomSheet = false },
            onMoveToAlbum = { targetAlbumId ->
                onMoveMedia(selectedMediaItemIds, targetAlbumId)
                selectedMediaItemIds = emptySet()
                showMoveBottomSheet = false
            },
            onAddAlbum = { newAlbumName ->
                onAddAlbum(newAlbumName)
            },
            title = "Move to Album",
        )
    }

    if (showDeleteDialog) {
        DeleteDialog(
            itemCount = selectedMediaItemIds.size,
            onDismiss = { showDeleteDialog = false },
            onConfirm = {
                onDeleteMedia(selectedMediaItemIds)
                selectedMediaItemIds = emptySet()
                showDeleteDialog = false
            },
        )
    }

    if (showDeleteAlbumsDialog) {
        DeleteAlbumsDialog(
            itemCount = selectedAlbumIds.size,
            onDismiss = { showDeleteAlbumsDialog = false },
            onConfirm = {
                onDeleteAlbums(selectedAlbumIds)
                selectedAlbumIds = emptySet()
                showDeleteAlbumsDialog = false
            },
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun GalleryTopBar(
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
        if (selectedItemCount > 0) {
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
        } else {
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
    }
}

private data class VideoThumbnailCache(
    val frames: Map<String, Bitmap?> = emptyMap(),
    val isLoading: Boolean = true,
)

@Composable
internal fun DeleteDialog(
    itemCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete Media") },
        text = { Text("Are you sure you want to delete $itemCount selected items? This action cannot be undone.") },
        confirmButton = {
            EnclaveTextButton(
                text = "Delete",
                onClick = onConfirm,
                color = EnclaveThemeAccessor.colors.error,
            )
        },
        dismissButton = {
            EnclaveTextButton(text = "Cancel", onClick = onDismiss)
        },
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
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete Albums") },
        text = { Text("Delete $itemCount album(s)? Media inside will be moved to the Default Album.") },
        confirmButton = {
            EnclaveTextButton(
                text = "Delete",
                onClick = onConfirm,
                color = EnclaveThemeAccessor.colors.error,
            )
        },
        dismissButton = {
            EnclaveTextButton(text = "Cancel", onClick = onDismiss)
        },
        modifier = modifier,
    )
}

