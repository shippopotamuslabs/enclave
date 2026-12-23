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
import androidx.compose.foundation.layout.RowScope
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
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveConfirmDialog
import com.browntowndev.enclave.core.ui.component.dialog.RenameAlbumDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.sheet.MoveToAlbumBottomSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.core.ui.util.loadVideoFrame
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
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
    val isAddAlbumDialogOpenState = rememberSaveable { mutableStateOf(false) }
    val isRenameAlbumDialogOpenState = rememberSaveable { mutableStateOf(false) }
    val selectedAlbumIdState = rememberSaveable { mutableStateOf<String?>(null) }
    val selectedAlbumIdsState = rememberSaveable { mutableStateOf(emptySet<String>()) }
    val selectedMediaItemIdsState = rememberSaveable { mutableStateOf(emptySet<String>()) }
    val showMoveBottomSheetState = rememberSaveable { mutableStateOf(false) }
    val showDeleteDialogState = rememberSaveable { mutableStateOf(false) }
    val showDeleteAlbumsDialogState = rememberSaveable { mutableStateOf(false) }
    val state = GalleryScreenState(
        isAddAlbumDialogOpenState, isRenameAlbumDialogOpenState, selectedAlbumIdState, selectedAlbumIdsState,
        selectedMediaItemIdsState, showMoveBottomSheetState, showDeleteDialogState, showDeleteAlbumsDialogState)
    val derived = rememberGalleryDerived(uiState, state.selectedAlbumId, state.selectedAlbumIds, state.selectedMediaItemIds)

    // Overlay glass seam: see EnclaveTabScaffold KDoc; grids own chrome.top clearance.
    EnclaveTabScaffold(
        modifier = modifier,
        overlayTopBar = true,
        horizontalPadding = 0.dp,
        topBar = {
            GalleryTopBar(
                title = derived.selectedAlbum?.name ?: "Gallery",
                selectedItemCount = derived.topBarFlags.selectionCount,
                selectedMediaItemCount = state.selectedMediaItemIds.size,
                showAddAlbumIcon = state.selectedAlbumId == null,
                showRenameAlbumIcon = derived.topBarFlags.showRenameAlbumIcon,
                showDeleteIcon = derived.topBarFlags.showDeleteIcon,
                onBackClick = galleryBackAction(state, onBackClick),
                onClearSelectionClick = state::clearSelection,
                onAddAlbumClick = { state.isAddAlbumDialogOpen = true },
                onRenameClick = { state.isRenameAlbumDialogOpen = true },
                onShareClick = { onShareMedia(state.selectedMediaItemIds) },
                onMoveClick = { state.showMoveBottomSheet = true },
                onDeleteClick = galleryDeleteAction(state),
            )
        },
    ) { chrome ->
        GalleryAnimatedBody(
            galleryAnimatedBodyArgs = GalleryAnimatedBodyArgs(
                state = state,
                derived = derived,
                albums = uiState.albums,
                topPadding = chrome.top,
                onMediaItemMeasured = onMediaItemMeasured,
                onMediaClick = onMediaClick,
            ),
        )
    }

    GalleryDialogsSection(
        galleryDialogsSectionArgs = GalleryDialogsSectionArgs(
            state = state,
            derived = derived,
            albums = uiState.albums,
            onAddAlbum = onAddAlbum,
            onRenameAlbum = onRenameAlbum,
            onMoveMedia = onMoveMedia,
            onDeleteMedia = onDeleteMedia,
            onDeleteAlbums = onDeleteAlbums,
        ),
    )
}

private class GalleryScreenState(
    isAddAlbumDialogOpenState: androidx.compose.runtime.MutableState<Boolean>,
    isRenameAlbumDialogOpenState: androidx.compose.runtime.MutableState<Boolean>,
    selectedAlbumIdState: androidx.compose.runtime.MutableState<String?>,
    selectedAlbumIdsState: androidx.compose.runtime.MutableState<Set<String>>,
    selectedMediaItemIdsState: androidx.compose.runtime.MutableState<Set<String>>,
    showMoveBottomSheetState: androidx.compose.runtime.MutableState<Boolean>,
    showDeleteDialogState: androidx.compose.runtime.MutableState<Boolean>,
    showDeleteAlbumsDialogState: androidx.compose.runtime.MutableState<Boolean>,
) {
    var isAddAlbumDialogOpen by isAddAlbumDialogOpenState
    var isRenameAlbumDialogOpen by isRenameAlbumDialogOpenState
    var selectedAlbumId by selectedAlbumIdState
    var selectedAlbumIds by selectedAlbumIdsState
    var selectedMediaItemIds by selectedMediaItemIdsState
    var showMoveBottomSheet by showMoveBottomSheetState
    var showDeleteDialog by showDeleteDialogState
    var showDeleteAlbumsDialog by showDeleteAlbumsDialogState

    fun clearSelection() {
        selectedMediaItemIds = emptySet()
        selectedAlbumIds = emptySet()
    }

    fun toggleAlbumSelection(albumId: String) {
        selectedAlbumIds = selectedAlbumIds.toggledMembership(albumId)
    }

    fun toggleMediaSelection(itemId: String) {
        selectedMediaItemIds = selectedMediaItemIds.toggledMembership(itemId)
    }
}

private class GalleryDerived(
    val selectedAlbum: GalleryAlbumUi?,
    val frames: Map<String, Bitmap?>,
    val isPreparingGallery: Boolean,
    val topBarFlags: GalleryTopBarFlags,
)

@Composable
private fun rememberGalleryDerived(
    uiState: GalleryUiState,
    selectedAlbumId: String?,
    selectedAlbumIds: Set<String>,
    selectedMediaItemIds: Set<String>,
): GalleryDerived {
    val context = LocalContext.current
    val selectedAlbum = rememberSelectedGalleryAlbum(albums = uiState.albums, selectedAlbumId = selectedAlbumId)
    val videoItems = rememberGalleryVideoItems(albums = uiState.albums)
    val videoThumbnailCache = rememberGalleryVideoThumbnailCache(videoItems = videoItems, context = context)
    return GalleryDerived(
        selectedAlbum = selectedAlbum,
        frames = videoThumbnailCache.frames,
        isPreparingGallery = uiState.isLoading || videoThumbnailCache.isLoading,
        topBarFlags =
            galleryTopBarFlags(
                selectedAlbumId = selectedAlbumId,
                selectedAlbumIds = selectedAlbumIds,
                selectedMediaItemIds = selectedMediaItemIds,
            ),
    )
}

private fun galleryBackAction(
    state: GalleryScreenState,
    onNavigateBack: () -> Unit,
): () -> Unit = {
    handleGalleryBack(
        handleGalleryBackArgs = HandleGalleryBackArgs(
            selectedMediaItemIds = state.selectedMediaItemIds,
            selectedAlbumIds = state.selectedAlbumIds,
            selectedAlbumId = state.selectedAlbumId,
            onClearMediaSelection = { state.selectedMediaItemIds = emptySet() },
            onClearAlbumSelection = { state.selectedAlbumIds = emptySet() },
            onClearAlbum = { state.selectedAlbumId = null },
            onNavigateBack = onNavigateBack,
        ),
    )
}

private fun galleryDeleteAction(state: GalleryScreenState): () -> Unit = {
    if (state.selectedAlbumIds.isNotEmpty()) {
        state.showDeleteAlbumsDialog = true
    } else {
        state.showDeleteDialog = true
    }
}

private fun galleryAlbumClickAction(state: GalleryScreenState): (String) -> Unit = { albumId ->
    handleGalleryAlbumClick(
        selectedAlbumIds = state.selectedAlbumIds,
        albumId = albumId,
        openAlbum = { state.selectedAlbumId = it },
        selectionChange = { state.selectedAlbumIds = it },
    )
}

private fun galleryAddAlbumConfirm(
    state: GalleryScreenState,
    onAddAlbum: (String) -> Unit,
): (String) -> Unit = { albumName ->
    onAddAlbum(albumName)
    state.isAddAlbumDialogOpen = false
}

private fun galleryRenameAlbumConfirm(
    state: GalleryScreenState,
    derived: GalleryDerived,
    onRenameAlbum: (String, String) -> Unit,
): (String) -> Unit = { newName ->
    onRenameAlbum(selectedAlbumIdForRename(derived.selectedAlbum).orEmpty(), newName)
    state.isRenameAlbumDialogOpen = false
}

private fun galleryMoveAction(
    state: GalleryScreenState,
    onMoveMedia: (Set<String>, String) -> Unit,
): (String) -> Unit = { targetAlbumId ->
    onMoveMedia(state.selectedMediaItemIds, targetAlbumId)
    state.selectedMediaItemIds = emptySet()
    state.showMoveBottomSheet = false
}

private fun galleryDeleteMediaAction(
    state: GalleryScreenState,
    onDeleteMedia: (Set<String>) -> Unit,
): () -> Unit = {
    onDeleteMedia(state.selectedMediaItemIds)
    state.selectedMediaItemIds = emptySet()
    state.showDeleteDialog = false
}

private fun galleryDeleteAlbumsAction(
    state: GalleryScreenState,
    onDeleteAlbums: (Set<String>) -> Unit,
): () -> Unit = {
    onDeleteAlbums(state.selectedAlbumIds)
    state.selectedAlbumIds = emptySet()
    state.showDeleteAlbumsDialog = false
}

private data class GalleryAnimatedBodyArgs(
    val state: GalleryScreenState,
    val derived: GalleryDerived,
    val albums: List<GalleryAlbumUi>,
    val topPadding: androidx.compose.ui.unit.Dp,
    val onMediaItemMeasured: (String, Float) -> Unit,
    val onMediaClick: (String, String) -> Unit,
)

@Composable
private fun GalleryAnimatedBody(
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

private data class GalleryDialogsSectionArgs(
    val state: GalleryScreenState,
    val derived: GalleryDerived,
    val albums: List<GalleryAlbumUi>,
    val onAddAlbum: (String) -> Unit,
    val onRenameAlbum: (String, String) -> Unit,
    val onMoveMedia: (Set<String>, String) -> Unit,
    val onDeleteMedia: (Set<String>) -> Unit,
    val onDeleteAlbums: (Set<String>) -> Unit,
)

@Composable
private fun GalleryDialogsSection(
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
private fun rememberSelectedGalleryAlbum(
    albums: List<GalleryAlbumUi>,
    selectedAlbumId: String?,
): GalleryAlbumUi? =
    remember(albums, selectedAlbumId) {
        albums.firstOrNull { album -> album.id == selectedAlbumId }
    }

@Composable
private fun rememberGalleryVideoItems(albums: List<GalleryAlbumUi>): List<StudioMediaUi> =
    remember(albums) {
        albums
            .flatMap { album -> album.items }
            .filter { item -> item.mediaType == AlbumMediaTypeUi.VIDEO }
            .distinctBy { item -> item.id }
    }

private fun selectedAlbumIdForRename(selectedAlbum: GalleryAlbumUi?): String? = selectedAlbum?.id

private fun Set<String>.toggledMembership(itemId: String): Set<String> =
    if (itemId in this) this - itemId else this + itemId

private fun handleGalleryAlbumClick(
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

private data class HandleGalleryBackArgs(
    val selectedMediaItemIds: Set<String>,
    val selectedAlbumIds: Set<String>,
    val selectedAlbumId: String?,
    val onClearMediaSelection: () -> Unit,
    val onClearAlbumSelection: () -> Unit,
    val onClearAlbum: () -> Unit,
    val onNavigateBack: () -> Unit,
)

private fun handleGalleryBack(
    handleGalleryBackArgs: HandleGalleryBackArgs,
) {
    when {
        handleGalleryBackArgs.selectedMediaItemIds.isNotEmpty() -> handleGalleryBackArgs.onClearMediaSelection()
        handleGalleryBackArgs.selectedAlbumIds.isNotEmpty() -> handleGalleryBackArgs.onClearAlbumSelection()
        handleGalleryBackArgs.selectedAlbumId != null -> handleGalleryBackArgs.onClearAlbum()
        else -> handleGalleryBackArgs.onNavigateBack()
    }
}

private data class GalleryTopBarFlags(
    val selectionCount: Int,
    val showRenameAlbumIcon: Boolean,
    val showDeleteIcon: Boolean,
)

private fun galleryTopBarFlags(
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

@Composable
private fun rememberGalleryVideoThumbnailCache(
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

private fun AnimatedContentTransitionScope<GalleryAlbumUi?>.galleryAlbumTransition(
    targetAlbum: GalleryAlbumUi?,
): androidx.compose.animation.ContentTransform =
    if (targetAlbum != null) {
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

private data class GalleryAlbumBodyArgs(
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
private fun GalleryAlbumBody(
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

private data class GalleryAlbumDialogsArgs(
    val isAddAlbumDialogOpen: Boolean,
    val isRenameAlbumDialogOpen: Boolean,
    val selectedAlbum: GalleryAlbumUi?,
    val onDismissAddAlbum: () -> Unit,
    val onConfirmAddAlbum: (String) -> Unit,
    val onDismissRenameAlbum: () -> Unit,
    val onConfirmRenameAlbum: (String) -> Unit,
)

@Composable
private fun GalleryAlbumDialogs(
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

private data class GalleryMediaDialogsArgs(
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
private fun GalleryMediaDialogs(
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

