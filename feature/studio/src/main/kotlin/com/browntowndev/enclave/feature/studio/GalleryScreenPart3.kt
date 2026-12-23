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
import androidx.compose.foundation.layout.size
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
internal fun rememberGalleryVideoThumbnailCache(
    videoItems: List<StudioMediaUi>,
    context: android.content.Context,
): VideoThumbnailCache {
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
    return videoThumbnailCache
}

private const val GALLERY_TRANSITION_DAMPING_RATIO = 0.8f
private const val GALLERY_TRANSITION_STIFFNESS = 300f
private const val GALLERY_TRANSITION_SCALE = 0.92f
private const val GALLERY_TRANSITION_DURATION_MS = 250

internal fun AnimatedContentTransitionScope<GalleryAlbumUi?>.galleryAlbumTransition(
    targetAlbum: GalleryAlbumUi?,
): androidx.compose.animation.ContentTransform =
    if (targetAlbum != null) {
        (
            slideIntoContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Up,
                animationSpec = spring(dampingRatio = GALLERY_TRANSITION_DAMPING_RATIO, stiffness = GALLERY_TRANSITION_STIFFNESS),
            ) + fadeIn(tween(GALLERY_TRANSITION_DURATION_MS))
        ).togetherWith(
            scaleOut(
                targetScale = GALLERY_TRANSITION_SCALE,
                animationSpec = tween(GALLERY_TRANSITION_DURATION_MS),
            ) + fadeOut(tween(GALLERY_TRANSITION_DURATION_MS)),
        )
    } else {
        (
            scaleIn(
                initialScale = GALLERY_TRANSITION_SCALE,
                animationSpec = tween(GALLERY_TRANSITION_DURATION_MS),
            ) + fadeIn(tween(GALLERY_TRANSITION_DURATION_MS))
        ).togetherWith(
            slideOutOfContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Down,
                animationSpec = spring(dampingRatio = GALLERY_TRANSITION_DAMPING_RATIO, stiffness = GALLERY_TRANSITION_STIFFNESS),
            ) + fadeOut(tween(GALLERY_TRANSITION_DURATION_MS)),
        )
    }

internal data class GalleryAlbumBodyArgs(
    val targetAlbum: GalleryAlbumUi?,
    val isPreparingGallery: Boolean,
    val topPadding: androidx.compose.ui.unit.Dp,
    val albums: List<GalleryAlbumUi>,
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
internal fun GalleryAlbumBody(
    galleryAlbumBodyArgs: GalleryAlbumBodyArgs,
) {
    if (galleryAlbumBodyArgs.isPreparingGallery && galleryAlbumBodyArgs.targetAlbum == null) {
        AlbumSkeletonGrid(
            topPadding = galleryAlbumBodyArgs.topPadding,
        )
    } else if (galleryAlbumBodyArgs.targetAlbum == null) {
        AlbumGrid(
            albumGridArgs = AlbumGridArgs(
                albums = galleryAlbumBodyArgs.albums,
                selectedAlbumIds = galleryAlbumBodyArgs.selectedAlbumIds,
                videoThumbnails = galleryAlbumBodyArgs.videoThumbnails,
                onAlbumClick = galleryAlbumBodyArgs.onAlbumClick,
                onAlbumSelectionToggled = galleryAlbumBodyArgs.onAlbumSelectionToggled,
                topPadding = galleryAlbumBodyArgs.topPadding,
            ),
        )
    } else {
        AlbumItemGrid(
            albumItemGridArgs = AlbumItemGridArgs(
                album = galleryAlbumBodyArgs.targetAlbum,
                selectedMediaItemIds = galleryAlbumBodyArgs.selectedMediaItemIds,
                videoThumbnails = galleryAlbumBodyArgs.videoThumbnails,
                onMediaItemMeasured = galleryAlbumBodyArgs.onMediaItemMeasured,
                onMediaItemClick = { itemId ->
                galleryAlbumBodyArgs.onMediaClick(galleryAlbumBodyArgs.targetAlbum.id, itemId)
            },
                onMediaItemSelectionToggled = galleryAlbumBodyArgs.onMediaItemSelectionToggled,
                topPadding = galleryAlbumBodyArgs.topPadding,
            ),
        )
    }
}

internal data class GalleryAlbumDialogsArgs(
    val isAddAlbumDialogOpen: Boolean,
    val isRenameAlbumDialogOpen: Boolean,
    val selectedAlbum: GalleryAlbumUi?,
    val onDismissAddAlbum: () -> Unit,
    val onConfirmAddAlbum: (String) -> Unit,
    val onDismissRenameAlbum: () -> Unit,
    val onConfirmRenameAlbum: (String) -> Unit,
)

@Composable
internal fun GalleryAlbumDialogs(
    galleryAlbumDialogsArgs: GalleryAlbumDialogsArgs,
) {
    if (galleryAlbumDialogsArgs.isAddAlbumDialogOpen) {
        AddAlbumDialog(
            onDismiss = galleryAlbumDialogsArgs.onDismissAddAlbum,
            onConfirm = galleryAlbumDialogsArgs.onConfirmAddAlbum,
        )
    }

    if (galleryAlbumDialogsArgs.isRenameAlbumDialogOpen && galleryAlbumDialogsArgs.selectedAlbum != null) {
        RenameAlbumDialog(
            currentName = galleryAlbumDialogsArgs.selectedAlbum.name,
            onDismiss = galleryAlbumDialogsArgs.onDismissRenameAlbum,
            onConfirm = galleryAlbumDialogsArgs.onConfirmRenameAlbum,
        )
    }
}

internal data class GalleryMediaDialogsArgs(
    val albums: List<GalleryAlbumUi>,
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
internal fun GalleryMediaDialogs(
    galleryMediaDialogsArgs: GalleryMediaDialogsArgs,
) {
    if (galleryMediaDialogsArgs.showMoveBottomSheet) {
        MoveToAlbumBottomSheet(
            albums = galleryMediaDialogsArgs.albums.map { it.toAlbumSelectionItem() },
            onDismiss = galleryMediaDialogsArgs.onDismissMove,
            onMoveToAlbum = galleryMediaDialogsArgs.onMoveToAlbum,
            onAddAlbum = galleryMediaDialogsArgs.onAddAlbum,
            title = "Move to Album",
        )
    }

    if (galleryMediaDialogsArgs.showDeleteDialog) {
        DeleteDialog(
            itemCount = galleryMediaDialogsArgs.selectedMediaItemIds.size,
            onDismiss = galleryMediaDialogsArgs.onDismissDelete,
            onConfirm = galleryMediaDialogsArgs.onConfirmDelete,
        )
    }

    if (galleryMediaDialogsArgs.showDeleteAlbumsDialog) {
        DeleteAlbumsDialog(
            itemCount = galleryMediaDialogsArgs.selectedAlbumIds.size,
            onDismiss = galleryMediaDialogsArgs.onDismissDeleteAlbums,
            onConfirm = galleryMediaDialogsArgs.onConfirmDeleteAlbums,
        )
    }
}

internal data class VideoThumbnailCache(
    val frames: Map<String, Bitmap?> = emptyMap(),
    val isLoading: Boolean = true,
)
