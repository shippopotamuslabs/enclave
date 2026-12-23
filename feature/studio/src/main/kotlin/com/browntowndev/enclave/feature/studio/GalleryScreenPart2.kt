package com.browntowndev.enclave.feature.studio

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi

private fun galleryDeleteAlbumsAction(
    state: GalleryScreenState,
    onDeleteAlbums: (Set<String>) -> Unit,
): () -> Unit = {
    onDeleteAlbums(state.selectedAlbumIds)
    state.selectedAlbumIds = emptySet()
    state.showDeleteAlbumsDialog = false
}

@Composable
internal fun GalleryAnimatedBody(
    galleryAnimatedBodyArgs: GalleryAnimatedBodyArgs,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize(),
    ) {
        AnimatedContent(
            targetState = galleryAnimatedBodyArgs.derived.selectedAlbum,
            label = "album_transition",
            contentKey = { it?.id ?: "root" },
            transitionSpec = { galleryAlbumTransition(targetState) },
        ) { targetAlbum ->
            GalleryAlbumBody(
                galleryAlbumBodyArgs = GalleryAlbumBodyArgs(
                    targetAlbum = targetAlbum,
                    isPreparingGallery = galleryAnimatedBodyArgs.derived.isPreparingGallery,
                    topPadding = galleryAnimatedBodyArgs.topPadding,
                    albums = galleryAnimatedBodyArgs.albums,
                    selectedAlbumIds = galleryAnimatedBodyArgs.state.selectedAlbumIds,
                    selectedMediaItemIds = galleryAnimatedBodyArgs.state.selectedMediaItemIds,
                    videoThumbnails = galleryAnimatedBodyArgs.derived.frames,
                    onMediaItemMeasured = galleryAnimatedBodyArgs.onMediaItemMeasured,
                    onMediaClick = galleryAnimatedBodyArgs.onMediaClick,
                    onAlbumClick = galleryAlbumClickAction(galleryAnimatedBodyArgs.state),
                    onAlbumSelectionToggled = galleryAnimatedBodyArgs.state::toggleAlbumSelection,
                    onMediaItemSelectionToggled = galleryAnimatedBodyArgs.state::toggleMediaSelection,
                ),
            )
        }
    }
}

@Composable
internal fun GalleryDialogsSection(
    galleryDialogsSectionArgs: GalleryDialogsSectionArgs,
) {
    GalleryAlbumDialogs(
        galleryAlbumDialogsArgs = GalleryAlbumDialogsArgs(
            isAddAlbumDialogOpen = galleryDialogsSectionArgs.state.isAddAlbumDialogOpen,
            isRenameAlbumDialogOpen = galleryDialogsSectionArgs.state.isRenameAlbumDialogOpen,
            selectedAlbum = galleryDialogsSectionArgs.derived.selectedAlbum,
            onDismissAddAlbum = { galleryDialogsSectionArgs.state.isAddAlbumDialogOpen = false },
            onConfirmAddAlbum = galleryAddAlbumConfirm(galleryDialogsSectionArgs.state, galleryDialogsSectionArgs.onAddAlbum),
            onDismissRenameAlbum = { galleryDialogsSectionArgs.state.isRenameAlbumDialogOpen = false },
            onConfirmRenameAlbum =
                galleryRenameAlbumConfirm(galleryDialogsSectionArgs
                    .state, galleryDialogsSectionArgs
                    
                    .derived, galleryDialogsSectionArgs
                    .onRenameAlbum),
        ),
    )
    GalleryMediaDialogs(
        galleryMediaDialogsArgs = GalleryMediaDialogsArgs(
            albums = galleryDialogsSectionArgs.albums,
            selectedMediaItemIds = galleryDialogsSectionArgs.state.selectedMediaItemIds,
            selectedAlbumIds = galleryDialogsSectionArgs.state.selectedAlbumIds,
            showMoveBottomSheet = galleryDialogsSectionArgs.state.showMoveBottomSheet,
            showDeleteDialog = galleryDialogsSectionArgs.state.showDeleteDialog,
            showDeleteAlbumsDialog = galleryDialogsSectionArgs.state.showDeleteAlbumsDialog,
            onDismissMove = { galleryDialogsSectionArgs.state.showMoveBottomSheet = false },
            onMoveToAlbum = galleryMoveAction(galleryDialogsSectionArgs.state, galleryDialogsSectionArgs.onMoveMedia),
            onAddAlbum = galleryDialogsSectionArgs.onAddAlbum,
            onDismissDelete = { galleryDialogsSectionArgs.state.showDeleteDialog = false },
            onConfirmDelete = galleryDeleteMediaAction(galleryDialogsSectionArgs.state, galleryDialogsSectionArgs.onDeleteMedia),
            onDismissDeleteAlbums = { galleryDialogsSectionArgs.state.showDeleteAlbumsDialog = false },
            onConfirmDeleteAlbums = galleryDeleteAlbumsAction(galleryDialogsSectionArgs.state, galleryDialogsSectionArgs.onDeleteAlbums),
        ),
    )
}

@Composable
internal fun rememberSelectedGalleryAlbum(
    albums: List<GalleryAlbumUi>,
    selectedAlbumId: String?,
): GalleryAlbumUi? =
    remember(albums, selectedAlbumId) {
        albums.firstOrNull { album -> album.id == selectedAlbumId }
    }

@Composable
internal fun rememberGalleryVideoItems(albums: List<GalleryAlbumUi>): List<StudioMediaUi> =
    remember(albums) {
        albums
            .flatMap { album -> album.items }
            .filter { item -> item.mediaType == AlbumMediaTypeUi.VIDEO }
            .distinctBy { item -> item.id }
    }

internal fun selectedAlbumIdForRename(selectedAlbum: GalleryAlbumUi?): String? = selectedAlbum?.id

internal fun Set<String>.toggledMembership(itemId: String): Set<String> =
    if (itemId in this) this - itemId else this + itemId

internal fun handleGalleryAlbumClick(
    selectedAlbumIds: Set<String>,
    albumId: String,
    openAlbum: (String) -> Unit,
    selectionChange: (Set<String>) -> Unit,
) {
    if (selectedAlbumIds.isNotEmpty()) {
        selectionChange(selectedAlbumIds.toggledMembership(albumId))
    } else {
        openAlbum(albumId)
    }
}

internal fun handleGalleryBack(
    handleGalleryBackArgs: HandleGalleryBackArgs,
) {
    when {
        handleGalleryBackArgs.selectedMediaItemIds.isNotEmpty() -> handleGalleryBackArgs.onClearMediaSelection()
        handleGalleryBackArgs.selectedAlbumIds.isNotEmpty() -> handleGalleryBackArgs.onClearAlbumSelection()
        handleGalleryBackArgs.selectedAlbumId != null -> handleGalleryBackArgs.onClearAlbum()
        else -> handleGalleryBackArgs.onNavigateBack()
    }
}

internal fun galleryTopBarFlags(
    selectedAlbumId: String?,
    selectedAlbumIds: Set<String>,
    selectedMediaItemIds: Set<String>,
): GalleryTopBarFlags {
    val selectionCount = selectedMediaItemIds.size + selectedAlbumIds.size
    val isDefaultAlbumSelected = DEFAULT_GALLERY_ALBUM_ID in selectedAlbumIds
    return GalleryTopBarFlags(
        selectionCount = selectionCount,
        showRenameAlbumIcon =
            selectedAlbumId != null &&
                selectedAlbumId != DEFAULT_GALLERY_ALBUM_ID &&
                selectedMediaItemIds.isEmpty(),
        showDeleteIcon = selectionCount > 0 && !isDefaultAlbumSelected,
    )
}
