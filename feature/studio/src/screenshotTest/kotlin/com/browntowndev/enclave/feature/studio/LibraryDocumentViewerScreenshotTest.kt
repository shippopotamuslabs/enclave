package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import java.util.Base64

private val viewerWhitePagePng: ByteArray =
    Base64
        .getDecoder()
        .decode("iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAIAAAAmkwkpAAAAD0lEQVR4nGP4jwQYiOMAANuQL9FuRbCyAAAAAElFTkSuQmCC")

private val viewerFallbackSample =
    LibraryDocumentPreviewUi(
        title = "Quarterly Plan.docx",
        previewUri = null,
        badgeLabel = "DOCX",
        previewIcon = LibraryPreviewTileIcon.DOCUMENT,
        excerpt = null,
    )

private fun viewerStateLoading() =
    LibraryDocumentViewerUiState(
        itemId = "html-1",
        kind = LibraryDocumentViewerKind.LOADING,
        title = "Living Playbook",
    )

private fun viewerStateHtml(snackbarMessage: String? = null) =
    LibraryDocumentViewerUiState(
        itemId = "html-1",
        kind = LibraryDocumentViewerKind.HTML,
        title = "Living Playbook",
        content =
            LibraryDocumentContent.Html(
                htmlText = "<html><body><h1>Playbook</h1></body></html>",
                initialStateJson = "{\"checked\":true}",
            ),
        pinnedToHistory = true,
        snackbarMessage = snackbarMessage,
    )

private fun viewerStatePdf() =
    LibraryDocumentViewerUiState(
        itemId = "pdf-1",
        kind = LibraryDocumentViewerKind.PDF,
        title = "Quarterly Plan.pdf",
        content = LibraryDocumentContent.Pdf(pageCount = 2, pdfPages = viewerPdfPages),
    )

private val viewerPdfPages = mapOf(0 to viewerWhitePagePng, 1 to viewerWhitePagePng)

private fun viewerStateFallback() =
    LibraryDocumentViewerUiState(
        itemId = "docx-1",
        kind = LibraryDocumentViewerKind.FALLBACK,
        title = "Quarterly Plan.docx",
    )

@Composable
private fun DocumentViewerScene(
    state: LibraryDocumentViewerUiState,
    preview: LibraryDocumentPreviewUi? = null,
) {
    Box(modifier = Modifier.size(360.dp, 640.dp)) {
        LibraryDocumentViewerContent(
            state = state,
            preview = preview,
            navigationActions =
                LibraryDocumentViewerNavigationActions(
                    onNavigateBack = {},
                    onOpenInLibrary = {},
                    onShare = {},
                    onDelete = {},
                ),
            viewerActions =
                LibraryDocumentViewerActions(
                    onTogglePinnedToHistory = {},
                    onStateChanged = {},
                    onPdfPageRequested = {},
                    onConsumeSnackbar = {},
                ),
        )
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Loading Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentViewerLoadingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DocumentViewerScene(state = viewerStateLoading())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Loading Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentViewerLoadingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DocumentViewerScene(state = viewerStateLoading())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Html Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentViewerHtmlTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DocumentViewerScene(state = viewerStateHtml())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Html Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentViewerHtmlTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DocumentViewerScene(state = viewerStateHtml())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Html Snackbar Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentViewerHtmlSnackbarTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DocumentViewerScene(state = viewerStateHtml(snackbarMessage = "Could not save document state"))
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Html Snackbar Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentViewerHtmlSnackbarTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DocumentViewerScene(state = viewerStateHtml(snackbarMessage = "Could not save document state"))
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Pdf Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentViewerPdfTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DocumentViewerScene(state = viewerStatePdf())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Pdf Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentViewerPdfTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DocumentViewerScene(state = viewerStatePdf())
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Fallback Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentViewerFallbackTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DocumentViewerScene(state = viewerStateFallback(), preview = viewerFallbackSample)
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentViewer Fallback Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentViewerFallbackTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DocumentViewerScene(state = viewerStateFallback(), preview = viewerFallbackSample)
    }
}
