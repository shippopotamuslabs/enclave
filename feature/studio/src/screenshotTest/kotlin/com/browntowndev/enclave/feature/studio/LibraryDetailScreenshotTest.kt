package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.core.ui.testing.EnclaveFullscreenActionsSheetScene
import com.browntowndev.enclave.core.ui.testing.EnclaveFullscreenDetailScene
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

private val libraryDetailSampleAsset =
    StudioMediaUi(
        id = "asset-1",
        localUri = "file:///preview.png",
        prompt = "Cinematic mountain lake at sunrise",
        mediaType = AlbumMediaTypeUi.IMAGE,
        createdAt = 1L,
    )

private val libraryDetailSampleActions =
    libraryDetailActions(
        asset = libraryDetailSampleAsset,
        hasImageToVideoModel = false,
        studioActions = LibraryDetailStudioActions(onEdit = {}, onAnimate = {}, onQuickAnimate = {}),
        fileActions =
            LibraryDetailFileActions(onSave = {}, onShare = {}, onMove = {}, onDelete = {}),
    )

@PreviewTest
@Preview(name = "LibraryDetail Tonal Light", showBackground = true)
@Composable
fun LibraryDetailTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveFullscreenDetailScene(prompt = libraryDetailSampleAsset.prompt, actions = libraryDetailSampleActions, useHost = false)
    }
}

@PreviewTest
@Preview(name = "LibraryDetail Tonal Dark", showBackground = true)
@Composable
fun LibraryDetailTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveFullscreenDetailScene(prompt = libraryDetailSampleAsset.prompt, actions = libraryDetailSampleActions, useHost = false)
    }
}

@PreviewTest
@Preview(name = "LibraryDetail Tonal Glass Light", showBackground = true)
@Composable
fun LibraryDetailTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveFullscreenDetailScene(prompt = libraryDetailSampleAsset.prompt, actions = libraryDetailSampleActions, useHost = true)
    }
}

@PreviewTest
@Preview(name = "LibraryDetail Tonal Glass Dark", showBackground = true)
@Composable
fun LibraryDetailTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveFullscreenDetailScene(prompt = libraryDetailSampleAsset.prompt, actions = libraryDetailSampleActions, useHost = true)
    }
}

@PreviewTest
@Preview(name = "LibraryDetailSheet Tonal Light", showBackground = true)
@Composable
fun LibraryDetailSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveFullscreenActionsSheetScene(actions = libraryDetailSampleActions)
    }
}

@PreviewTest
@Preview(name = "LibraryDetailSheet Tonal Dark", showBackground = true)
@Composable
fun LibraryDetailSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveFullscreenActionsSheetScene(actions = libraryDetailSampleActions)
    }
}

private val libraryDocumentPreviewSample =
    LibraryDocumentPreviewUi(
        title = "Quarterly Plan",
        previewUri = null,
        badgeLabel = "PDF",
        previewIcon = com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon.DOCUMENT,
        excerpt = null,
    )

@PreviewTest
@Preview(name = "LibraryDetail Document Tonal Light", showBackground = true)
@Composable
fun LibraryDetailDocumentTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        LibraryDetailScreen(
            albumId = "",
            assetId = "doc-1",
            albums = emptyList(),
            onNavigateBack = {},
            onShareMedia = {},
            onSendToStudio = { _, _, _ -> },
            onDeleteMedia = {},
            onMoveMedia = { _, _ -> },
            onAddAlbum = {},
            onSaveMedia = {},
            documentPreview = libraryDocumentPreviewSample,
        )
    }
}

@PreviewTest
@Preview(name = "LibraryDetail Document Tonal Dark", showBackground = true)
@Composable
fun LibraryDetailDocumentTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        LibraryDetailScreen(
            albumId = "",
            assetId = "doc-1",
            albums = emptyList(),
            onNavigateBack = {},
            onShareMedia = {},
            onSendToStudio = { _, _, _ -> },
            onDeleteMedia = {},
            onMoveMedia = { _, _ -> },
            onAddAlbum = {},
            onSaveMedia = {},
            documentPreview = libraryDocumentPreviewSample,
        )
    }
}
