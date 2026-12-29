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
    preview: LibraryDocumentPreviewUi?,
    callbacks: LibraryDocumentViewerCallbacks,
    modifier: Modifier = Modifier,
) {
    LibraryDocumentViewerContent(
        state = state,
        preview = preview,
        callbacks = callbacks,
        modifier = modifier,
    )
}

/**
 * Shows the document viewer when [state] and [preview] both describe a
 * document destination; returns false so the caller renders its pager.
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
        preview = preview,
        callbacks = callbacks,
        modifier = modifier,
    )
    return true
}
