package com.browntowndev.enclave.feature.studio

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.browntowndev.enclave.core.ui.component.dialog.AddAlbumDialog
import com.browntowndev.enclave.core.ui.component.dialog.RenameAlbumDialog
import com.browntowndev.enclave.core.ui.component.sheet.MoveToAlbumBottomSheet
import com.browntowndev.enclave.core.ui.util.loadVideoFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberLibraryVideoThumbnailCache(
    videoItems: List<StudioMediaUi>,
    context: android.content.Context,
): VideoThumbnailCache {
    val videoThumbnailKey =
        remember(videoItems) {
            videoItems.joinToString(separator = "|") { item -> "${item.id}:${item.bestUri}" }
        }
    val videoThumbnailCache by produceState(
        // A library with no videos has no thumbnails to wait for: start
        // populated instead of flashing the skeleton for one frame (the
        // block below re-enters loading whenever the key gains videos).
        initialValue = VideoThumbnailCache(isLoading = videoItems.isNotEmpty()),
        key1 = videoThumbnailKey,
    ) {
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
    return videoThumbnailCache
}

private const val LIBRARY_TRANSITION_DAMPING_RATIO = 0.8f
private const val LIBRARY_TRANSITION_STIFFNESS = 300f
private const val LIBRARY_TRANSITION_SCALE = 0.92f
private const val LIBRARY_TRANSITION_DURATION_MS = 250

internal fun AnimatedContentTransitionScope<LibraryAlbumUi?>.libraryAlbumTransition(
    targetAlbum: LibraryAlbumUi?,
): androidx.compose.animation.ContentTransform =
    if (targetAlbum != null) {
        (
            slideIntoContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Up,
                animationSpec = spring(dampingRatio = LIBRARY_TRANSITION_DAMPING_RATIO, stiffness = LIBRARY_TRANSITION_STIFFNESS),
            ) + fadeIn(tween(LIBRARY_TRANSITION_DURATION_MS))
        ).togetherWith(
            scaleOut(
                targetScale = LIBRARY_TRANSITION_SCALE,
                animationSpec = tween(LIBRARY_TRANSITION_DURATION_MS),
            ) + fadeOut(tween(LIBRARY_TRANSITION_DURATION_MS)),
        )
    } else {
        (
            scaleIn(
                initialScale = LIBRARY_TRANSITION_SCALE,
                animationSpec = tween(LIBRARY_TRANSITION_DURATION_MS),
            ) + fadeIn(tween(LIBRARY_TRANSITION_DURATION_MS))
        ).togetherWith(
            slideOutOfContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Down,
                animationSpec = spring(dampingRatio = LIBRARY_TRANSITION_DAMPING_RATIO, stiffness = LIBRARY_TRANSITION_STIFFNESS),
            ) + fadeOut(tween(LIBRARY_TRANSITION_DURATION_MS)),
        )
    }

internal data class LibraryAlbumBodyArgs(
    val targetAlbum: LibraryAlbumUi?,
    val isPreparingLibrary: Boolean,
    val topPadding: androidx.compose.ui.unit.Dp,
    val albums: List<LibraryAlbumUi>,
    val selectedAlbumIds: Set<String>,
    val selectedMediaItemIds: Set<String>,
    val videoThumbnails: Map<String, Bitmap?>,
    val onMediaItemMeasured: (String, Float) -> Unit,
    val onMediaClick: (String, String) -> Unit,
    val onAlbumClick: (String) -> Unit,
    val onAlbumSelectionToggled: (String) -> Unit,
    val onMediaItemSelectionToggled: (String) -> Unit,
)

@Composable
internal fun LibraryAlbumBody(
    libraryAlbumBodyArgs: LibraryAlbumBodyArgs,
) {
    if (libraryAlbumBodyArgs.isPreparingLibrary && libraryAlbumBodyArgs.targetAlbum == null) {
        AlbumSkeletonGrid(
            topPadding = libraryAlbumBodyArgs.topPadding,
        )
    } else if (libraryAlbumBodyArgs.targetAlbum == null) {
        AlbumGrid(
            albumGridArgs =
                AlbumGridArgs(
                    albums = libraryAlbumBodyArgs.albums,
                    selectedAlbumIds = libraryAlbumBodyArgs.selectedAlbumIds,
                    videoThumbnails = libraryAlbumBodyArgs.videoThumbnails,
                    onAlbumClick = libraryAlbumBodyArgs.onAlbumClick,
                    onAlbumSelectionToggled = libraryAlbumBodyArgs.onAlbumSelectionToggled,
                    topPadding = libraryAlbumBodyArgs.topPadding,
                ),
        )
    } else {
        AlbumItemGrid(
            albumItemGridArgs =
                AlbumItemGridArgs(
                    album = libraryAlbumBodyArgs.targetAlbum,
                    selectedMediaItemIds = libraryAlbumBodyArgs.selectedMediaItemIds,
                    videoThumbnails = libraryAlbumBodyArgs.videoThumbnails,
                    onMediaItemMeasured = libraryAlbumBodyArgs.onMediaItemMeasured,
                    onMediaItemClick = { itemId ->
                        libraryAlbumBodyArgs.onMediaClick(libraryAlbumBodyArgs.targetAlbum.id, itemId)
                    },
                    onMediaItemSelectionToggled = libraryAlbumBodyArgs.onMediaItemSelectionToggled,
                    topPadding = libraryAlbumBodyArgs.topPadding,
                ),
        )
    }
}

internal data class LibraryAlbumDialogsArgs(
    val isAddAlbumDialogOpen: Boolean,
    val isRenameAlbumDialogOpen: Boolean,
    val selectedAlbum: LibraryAlbumUi?,
    val onDismissAddAlbum: () -> Unit,
    val onConfirmAddAlbum: (String) -> Unit,
    val onDismissRenameAlbum: () -> Unit,
    val onConfirmRenameAlbum: (String) -> Unit,
)

@Composable
internal fun LibraryAlbumDialogs(
    libraryAlbumDialogsArgs: LibraryAlbumDialogsArgs,
) {
    if (libraryAlbumDialogsArgs.isAddAlbumDialogOpen) {
        AddAlbumDialog(
            onDismiss = libraryAlbumDialogsArgs.onDismissAddAlbum,
            onConfirm = libraryAlbumDialogsArgs.onConfirmAddAlbum,
        )
    }

    if (libraryAlbumDialogsArgs.isRenameAlbumDialogOpen && libraryAlbumDialogsArgs.selectedAlbum != null) {
        RenameAlbumDialog(
            currentName = libraryAlbumDialogsArgs.selectedAlbum.name,
            onDismiss = libraryAlbumDialogsArgs.onDismissRenameAlbum,
            onConfirm = libraryAlbumDialogsArgs.onConfirmRenameAlbum,
        )
    }
}

internal data class LibraryMediaDialogsArgs(
    val albums: List<LibraryAlbumUi>,
    val selectedMediaItemIds: Set<String>,
    val selectedAlbumIds: Set<String>,
    val showMoveBottomSheet: Boolean,
    val showDeleteDialog: Boolean,
    val showDeleteAlbumsDialog: Boolean,
    val onDismissMove: () -> Unit,
    val onMoveToAlbum: (String) -> Unit,
    val onAddAlbum: (String) -> Unit,
    val onDismissDelete: () -> Unit,
    val onConfirmDelete: () -> Unit,
    val onDismissDeleteAlbums: () -> Unit,
    val onConfirmDeleteAlbums: () -> Unit,
)

@Composable
internal fun LibraryMediaDialogs(
    libraryMediaDialogsArgs: LibraryMediaDialogsArgs,
) {
    if (libraryMediaDialogsArgs.showMoveBottomSheet) {
        MoveToAlbumBottomSheet(
            albums = libraryMediaDialogsArgs.albums.map { it.toAlbumSelectionItem() },
            onDismiss = libraryMediaDialogsArgs.onDismissMove,
            onMoveToAlbum = libraryMediaDialogsArgs.onMoveToAlbum,
            onAddAlbum = libraryMediaDialogsArgs.onAddAlbum,
            title = "Move to Album",
        )
    }

    if (libraryMediaDialogsArgs.showDeleteDialog) {
        DeleteDialog(
            itemCount = libraryMediaDialogsArgs.selectedMediaItemIds.size,
            onDismiss = libraryMediaDialogsArgs.onDismissDelete,
            onConfirm = libraryMediaDialogsArgs.onConfirmDelete,
        )
    }

    if (libraryMediaDialogsArgs.showDeleteAlbumsDialog) {
        DeleteAlbumsDialog(
            itemCount = libraryMediaDialogsArgs.selectedAlbumIds.size,
            onDismiss = libraryMediaDialogsArgs.onDismissDeleteAlbums,
            onConfirm = libraryMediaDialogsArgs.onConfirmDeleteAlbums,
        )
    }
}

internal data class VideoThumbnailCache(
    val frames: Map<String, Bitmap?> = emptyMap(),
    val isLoading: Boolean = true,
)
