package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Route-level host for the fullscreen document viewer (ENC-1088).
 * [LibraryDetailRoute] in `:app` chooses this over the media pager when the
 * opened asset is a Library document, so `LibraryDetailScreen` keeps its
 * media-only contract.
 */
@Composable
fun LibraryDocumentViewerRouteHost(
    state: LibraryDocumentViewerUiState,
    callbacks: LibraryDocumentViewerCallbacks,
    modifier: Modifier = Modifier,
) {
    LibraryDocumentViewerContent(
        state = state,
        callbacks = callbacks,
        modifier = modifier,
    )
}

/**
 * Shows the document viewer when [state] and [preview] both describe a
 * document destination; returns false so the caller renders its pager.
 * The preview only gates the route choice (ENC-1314): the viewer body no
 * longer renders it, so a document that fails to open shows its error
 * state instead of the preview tile.
 */
@Composable
fun LibraryDocumentViewerDestination(
    state: LibraryDocumentViewerUiState?,
    preview: LibraryDocumentPreviewUi?,
    callbacks: LibraryDocumentViewerCallbacks,
    modifier: Modifier = Modifier,
): Boolean {
    if (state == null || preview == null) return false
    LibraryDocumentViewerRouteHost(
        state = state,
        callbacks = callbacks,
        modifier = modifier,
    )
    return true
}
