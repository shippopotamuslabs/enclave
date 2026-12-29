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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.LaunchedEffect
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
    // ENC-1089: items with an ingest preview asset render it directly; only
    // legacy items without one pay grid-side frame extraction.
    val framesNeeded = videoItems.filter { item -> item.previewUri == null }
    val videoThumbnailKey =
        remember(videoItems) {
            videoItems.joinToString(separator = "|") { item -> "${item.id}:${item.bestUri}:${item.previewUri}" }
        }
    val videoThumbnailCache by produceState(
        // A library with no videos has no thumbnails to wait for: start
        // populated instead of flashing the skeleton for one frame (the
        // block below re-enters loading whenever the key gains videos).
        initialValue = VideoThumbnailCache(isLoading = framesNeeded.isNotEmpty()),
        key1 = videoThumbnailKey,
    ) {
        if (framesNeeded.isNotEmpty()) {
            value = VideoThumbnailCache(frames = value.frames, isLoading = true)
        }

        value =
            if (framesNeeded.isEmpty()) {
                VideoThumbnailCache(isLoading = false)
            } else {
                val frames =
                    withContext(Dispatchers.IO) {
                        framesNeeded.associate { item ->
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

/** Segment-switch action (ENC-1086): clears media and documents selection on switch. */
internal fun librarySegmentSelectAction(
    state: LibraryScreenState,
    currentSegment: LibrarySegmentUi,
    documentsController: LibraryDocumentsController?,
    onSelectSegment: (LibrarySegmentUi) -> Unit,
): (LibrarySegmentUi) -> Unit = { target: LibrarySegmentUi ->
    if (target != currentSegment) {
        state.clearSelection()
        documentsController?.clearSelection()
        onSelectSegment(target)
    }
}

/** Screen state holder plus derived album state and the stale-album reset (ENC-1086 extraction). */
@Composable
internal fun rememberLibraryScreenEffects(uiState: LibraryUiState): Pair<LibraryScreenState, LibraryDerived> {
    val state = rememberLibraryScreenState()
    val derived =
        rememberLibraryDerived(
            uiState,
            state.selectedAlbumId,
            state.selectedAlbumIds,
            state.selectedMediaItemIds,
        )
    LaunchedEffect(uiState.isLoading, state.selectedAlbumId, derived.selectedAlbum) {
        if (!uiState.isLoading && state.selectedAlbumId != null && derived.selectedAlbum == null) {
            state.selectedAlbumId = null
        }
    }
    return state to derived
}

@Composable
internal fun rememberLibraryDerived(
    uiState: LibraryUiState,
    selectedAlbumId: String?,
    selectedAlbumIds: Set<String>,
    selectedMediaItemIds: Set<String>,
): LibraryDerived {
    val context = LocalContext.current
    val selectedAlbum = rememberSelectedLibraryAlbum(albums = uiState.albums, selectedAlbumId = selectedAlbumId)
    val videoItems = rememberLibraryVideoItems(albums = uiState.albums)
    val videoThumbnailCache = rememberLibraryVideoThumbnailCache(videoItems = videoItems, context = context)
    return LibraryDerived(
        selectedAlbum = selectedAlbum,
        frames = videoThumbnailCache.frames,
        isPreparingLibrary = uiState.isLoading || videoThumbnailCache.isLoading,
        topBarFlags =
            libraryTopBarFlags(
                selectedAlbumId = selectedAlbum?.id,
                selectedAlbumIds = selectedAlbumIds,
                selectedMediaItemIds = selectedMediaItemIds,
            ),
    )
}
