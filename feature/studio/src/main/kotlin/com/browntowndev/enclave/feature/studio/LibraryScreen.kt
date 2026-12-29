package com.browntowndev.enclave.feature.studio

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold

@Composable
fun LibraryRoute(
    onNavigateBack: () -> Unit,
    onNavigateToDetail: (String, String) -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LibraryScreen(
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
        onSelectSegment = viewModel::selectSegment,
        documentsController = viewModel.documentsController,
    )
}

// ENC-943 (LongParameterList, 14 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun LibraryScreen(
    uiState: LibraryUiState,
    onBackClick: () -> Unit,
    onMediaClick: (String, String) -> Unit,
    onAddAlbum: (String) -> Unit,
    onRenameAlbum: (String, String) -> Unit,
    onDeleteAlbums: (Set<String>) -> Unit,
    onShareMedia: (Set<String>) -> Unit,
    onMediaItemMeasured: (String, Float) -> Unit,
    onDeleteMedia: (Set<String>) -> Unit,
    onMoveMedia: (Set<String>, String) -> Unit,
    onSelectSegment: (LibrarySegmentUi) -> Unit,
    documentsController: LibraryDocumentsController? = null,
    modifier: Modifier = Modifier,
) {
    val state = rememberLibraryScreenState()
    val derived = rememberLibraryDerived(uiState, state.selectedAlbumId, state.selectedAlbumIds, state.selectedMediaItemIds)

    LaunchedEffect(uiState.isLoading, state.selectedAlbumId, derived.selectedAlbum) {
        if (!uiState.isLoading && state.selectedAlbumId != null && derived.selectedAlbum == null) {
            state.selectedAlbumId = null
        }
    }

    EnclaveTabScaffold(
        modifier = modifier,
        overlayTopBar = true,
        horizontalPadding = 0.dp,
        topBar = {
            LibraryTopBar(
                title = derived.selectedAlbum?.name ?: "Library",
                selectedItemCount = derived.topBarFlags.selectionCount,
                selectedMediaItemCount = state.selectedMediaItemIds.size,
                showAddAlbumIcon = uiState.selectedSegment == LibrarySegmentUi.MEDIA && derived.selectedAlbum == null,
                showRenameAlbumIcon = derived.topBarFlags.showRenameAlbumIcon,
                showDeleteIcon = derived.topBarFlags.showDeleteIcon,
                onBackClick = libraryBackAction(state, onBackClick),
                onClearSelectionClick = state::clearSelection,
                onAddAlbumClick = { state.isAddAlbumDialogOpen = true },
                onRenameClick = { state.isRenameAlbumDialogOpen = true },
                onShareClick = { onShareMedia(state.selectedMediaItemIds) },
                onMoveClick = { state.showMoveBottomSheet = true },
                onDeleteClick = libraryDeleteAction(state),
            )
        },
    ) { chrome ->
        LibraryScreenBody(
            LibraryScreenBodyArgs(
                uiState = uiState,
                derived = derived,
                selectedAlbumIds = state.selectedAlbumIds,
                selectedMediaItemIds = state.selectedMediaItemIds,
                topPadding = chrome.top,
                onMediaItemMeasured = onMediaItemMeasured,
                onMediaClick = onMediaClick,
                onAlbumClick = libraryAlbumClickAction(state),
                onAlbumSelectionToggled = state::toggleAlbumSelection,
                onMediaItemSelectionToggled = state::toggleMediaSelection,
                onSelectSegment = { target ->
                    if (target != uiState.selectedSegment) {
                        state.clearSelection()
                        onSelectSegment(target)
                    }
                },
                documentsController = documentsController,
                onDocumentClick = onMediaClick,
            ),
        )
    }

    LibraryDialogsSection(
        LibraryDialogsSectionArgs(state, derived, uiState.albums, onAddAlbum, onRenameAlbum, onMoveMedia, onDeleteMedia, onDeleteAlbums),
    )
}

internal data class LibraryScreenBodyArgs(
    val uiState: LibraryUiState,
    val derived: LibraryDerived,
    val selectedAlbumIds: Set<String>,
    val selectedMediaItemIds: Set<String>,
    val topPadding: androidx.compose.ui.unit.Dp,
    val onMediaItemMeasured: (String, Float) -> Unit,
    val onMediaClick: (String, String) -> Unit,
    val onAlbumClick: (String) -> Unit,
    val onAlbumSelectionToggled: (String) -> Unit,
    val onMediaItemSelectionToggled: (String) -> Unit,
    val onSelectSegment: (LibrarySegmentUi) -> Unit,
    val documentsController: LibraryDocumentsController?,
    val onDocumentClick: (String, String) -> Unit,
)

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class LibraryScreenState(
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

internal class LibraryDerived(
    val selectedAlbum: LibraryAlbumUi?,
    val frames: Map<String, Bitmap?>,
    val isPreparingLibrary: Boolean,
    val topBarFlags: LibraryTopBarFlags,
)

@Composable
private fun rememberLibraryDerived(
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

private fun libraryBackAction(
    state: LibraryScreenState,
    onNavigateBack: () -> Unit,
): () -> Unit = {
    handleLibraryBack(
        handleLibraryBackArgs =
            HandleLibraryBackArgs(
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

private fun libraryDeleteAction(state: LibraryScreenState): () -> Unit = {
    if (state.selectedAlbumIds.isNotEmpty()) {
        state.showDeleteAlbumsDialog = true
    } else {
        state.showDeleteDialog = true
    }
}

internal fun libraryAlbumClickAction(state: LibraryScreenState): (String) -> Unit = { albumId ->
    handleLibraryAlbumClick(
        selectedAlbumIds = state.selectedAlbumIds,
        albumId = albumId,
        openAlbum = { state.selectedAlbumId = it },
        selectionChange = { state.selectedAlbumIds = it },
    )
}

internal fun libraryAddAlbumConfirm(
    state: LibraryScreenState,
    onAddAlbum: (String) -> Unit,
): (String) -> Unit = { albumName ->
    onAddAlbum(albumName)
    state.isAddAlbumDialogOpen = false
}

internal fun libraryRenameAlbumConfirm(
    state: LibraryScreenState,
    derived: LibraryDerived,
    onRenameAlbum: (String, String) -> Unit,
): (String) -> Unit = { newName ->
    onRenameAlbum(selectedAlbumIdForRename(derived.selectedAlbum).orEmpty(), newName)
    state.isRenameAlbumDialogOpen = false
}

internal fun libraryMoveAction(
    state: LibraryScreenState,
    onMoveMedia: (Set<String>, String) -> Unit,
): (String) -> Unit = { targetAlbumId ->
    onMoveMedia(state.selectedMediaItemIds, targetAlbumId)
    state.selectedMediaItemIds = emptySet()
    state.showMoveBottomSheet = false
}

internal fun libraryDeleteMediaAction(
    state: LibraryScreenState,
    onDeleteMedia: (Set<String>) -> Unit,
): () -> Unit = {
    onDeleteMedia(state.selectedMediaItemIds)
    state.selectedMediaItemIds = emptySet()
    state.showDeleteDialog = false
}

internal data class LibraryDialogsSectionArgs(
    val state: LibraryScreenState,
    val derived: LibraryDerived,
    val albums: List<LibraryAlbumUi>,
    val onAddAlbum: (String) -> Unit,
    val onRenameAlbum: (String, String) -> Unit,
    val onMoveMedia: (Set<String>, String) -> Unit,
    val onDeleteMedia: (Set<String>) -> Unit,
    val onDeleteAlbums: (Set<String>) -> Unit,
)

internal data class HandleLibraryBackArgs(
    val selectedMediaItemIds: Set<String>,
    val selectedAlbumIds: Set<String>,
    val selectedAlbumId: String?,
    val onClearMediaSelection: () -> Unit,
    val onClearAlbumSelection: () -> Unit,
    val onClearAlbum: () -> Unit,
    val onNavigateBack: () -> Unit,
)

internal data class LibraryTopBarFlags(
    val selectionCount: Int,
    val showRenameAlbumIcon: Boolean,
    val showDeleteIcon: Boolean,
)
