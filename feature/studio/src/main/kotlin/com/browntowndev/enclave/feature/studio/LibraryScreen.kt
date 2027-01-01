package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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

// ENC-1439 keep (LongParameterList): public library screen bound by the navigation graph and preview scenes; its 14 params are the distinct album/media-selection callbacks the destination contract threads in.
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
    val (state, derived) = rememberLibraryScreenEffects(uiState)

    EnclaveTabScaffold(
        modifier = modifier,
        overlayTopBar = true,
        horizontalPadding = 0.dp,
        topBar = {
            LibraryScreenTopBar(
                LibraryScreenTopBarArgs(state, derived, uiState, documentsController, onBackClick, onShareMedia),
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
                onSelectSegment =
                    librarySegmentSelectAction(
                        state = state,
                        currentSegment = uiState.selectedSegment,
                        documentsController = documentsController,
                        onSelectSegment = onSelectSegment,
                    ),
                documentsController = documentsController,
                onDocumentClick = onMediaClick,
            ),
        )
    }

    LibraryDialogsSection(
        LibraryDialogsSectionArgs(state, derived, uiState.albums, onAddAlbum, onRenameAlbum, onMoveMedia, onDeleteMedia, onDeleteAlbums),
    )
}
