package com.browntowndev.enclave.feature.studio

import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold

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

// ENC-943 (LongParameterList, 11 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class GalleryScreenState(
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

internal class GalleryDerived(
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

internal fun galleryAlbumClickAction(state: GalleryScreenState): (String) -> Unit = { albumId ->
    handleGalleryAlbumClick(
        selectedAlbumIds = state.selectedAlbumIds,
        albumId = albumId,
        openAlbum = { state.selectedAlbumId = it },
        selectionChange = { state.selectedAlbumIds = it },
    )
}

internal fun galleryAddAlbumConfirm(
    state: GalleryScreenState,
    onAddAlbum: (String) -> Unit,
): (String) -> Unit = { albumName ->
    onAddAlbum(albumName)
    state.isAddAlbumDialogOpen = false
}

internal fun galleryRenameAlbumConfirm(
    state: GalleryScreenState,
    derived: GalleryDerived,
    onRenameAlbum: (String, String) -> Unit,
): (String) -> Unit = { newName ->
    onRenameAlbum(selectedAlbumIdForRename(derived.selectedAlbum).orEmpty(), newName)
    state.isRenameAlbumDialogOpen = false
}

internal fun galleryMoveAction(
    state: GalleryScreenState,
    onMoveMedia: (Set<String>, String) -> Unit,
): (String) -> Unit = { targetAlbumId ->
    onMoveMedia(state.selectedMediaItemIds, targetAlbumId)
    state.selectedMediaItemIds = emptySet()
    state.showMoveBottomSheet = false
}

internal fun galleryDeleteMediaAction(
    state: GalleryScreenState,
    onDeleteMedia: (Set<String>) -> Unit,
): () -> Unit = {
    onDeleteMedia(state.selectedMediaItemIds)
    state.selectedMediaItemIds = emptySet()
    state.showDeleteDialog = false
}

internal data class GalleryAnimatedBodyArgs(
    val state: GalleryScreenState,
    val derived: GalleryDerived,
    val albums: List<GalleryAlbumUi>,
    val topPadding: androidx.compose.ui.unit.Dp,
    val onMediaItemMeasured: (String, Float) -> Unit,
    val onMediaClick: (String, String) -> Unit,
)

internal data class GalleryDialogsSectionArgs(
    val state: GalleryScreenState,
    val derived: GalleryDerived,
    val albums: List<GalleryAlbumUi>,
    val onAddAlbum: (String) -> Unit,
    val onRenameAlbum: (String, String) -> Unit,
    val onMoveMedia: (Set<String>, String) -> Unit,
    val onDeleteMedia: (Set<String>) -> Unit,
    val onDeleteAlbums: (Set<String>) -> Unit,
)

internal data class HandleGalleryBackArgs(
    val selectedMediaItemIds: Set<String>,
    val selectedAlbumIds: Set<String>,
    val selectedAlbumId: String?,
    val onClearMediaSelection: () -> Unit,
    val onClearAlbumSelection: () -> Unit,
    val onClearAlbum: () -> Unit,
    val onNavigateBack: () -> Unit,
)

internal data class GalleryTopBarFlags(
    val selectionCount: Int,
    val showRenameAlbumIcon: Boolean,
    val showDeleteIcon: Boolean,
)
