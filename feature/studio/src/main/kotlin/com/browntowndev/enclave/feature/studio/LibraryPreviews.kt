package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Preview(name = "Library Media Light", showBackground = true)
@Composable
private fun LibraryScreenMediaLightPreview() {
    EnclaveTheme(darkTheme = false) {
        LibraryPreviewScreen(selectedSegment = LibrarySegmentUi.MEDIA, isLoading = false)
    }
}

@Preview(name = "Library Media Dark", showBackground = true)
@Composable
private fun LibraryScreenMediaDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        LibraryPreviewScreen(selectedSegment = LibrarySegmentUi.MEDIA, isLoading = false)
    }
}

@Preview(name = "Library Documents Light", showBackground = true)
@Composable
private fun LibraryScreenDocumentsLightPreview() {
    EnclaveTheme(darkTheme = false) {
        LibraryPreviewScreen(selectedSegment = LibrarySegmentUi.DOCUMENTS, isLoading = false)
    }
}

@Preview(name = "Library Documents Dark", showBackground = true)
@Composable
private fun LibraryScreenDocumentsDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        LibraryPreviewScreen(selectedSegment = LibrarySegmentUi.DOCUMENTS, isLoading = false)
    }
}

@Preview(name = "Library Loading Light", showBackground = true)
@Composable
private fun LibraryScreenLoadingLightPreview() {
    EnclaveTheme(darkTheme = false) {
        LibraryPreviewScreen(selectedSegment = LibrarySegmentUi.DOCUMENTS, isLoading = true)
    }
}

@Preview(name = "Library Loading Dark", showBackground = true)
@Composable
private fun LibraryScreenLoadingDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        LibraryPreviewScreen(selectedSegment = LibrarySegmentUi.MEDIA, isLoading = true)
    }
}

@Composable
private fun LibraryPreviewScreen(
    selectedSegment: LibrarySegmentUi,
    isLoading: Boolean,
) {
    LibraryScreen(
        uiState =
            LibraryUiState(
                selectedSegment = selectedSegment,
                albums =
                    if (isLoading) {
                        emptyList()
                    } else {
                        listOf(
                            LibraryAlbumUi(
                                id = DEFAULT_GALLERY_ALBUM_ID,
                                name = "Default Album",
                                items = previewLibraryItems(),
                            ),
                            LibraryAlbumUi(
                                id = "album-1",
                                name = "Moodboards",
                                items = emptyList(),
                            ),
                        )
                    },
                isLoading = isLoading,
            ),
        onBackClick = {},
        onMediaClick = { _, _ -> },
        onAddAlbum = {},
        onRenameAlbum = { _, _ -> },
        onDeleteAlbums = {},
        onShareMedia = {},
        onDeleteMedia = {},
        onMoveMedia = { _, _ -> },
        onMediaItemMeasured = { _, _ -> },
        onSelectSegment = {},
    )
}

internal fun librarySampleItems(
    mediaType: AlbumMediaTypeUi,
    idPrefix: String,
    prompt: String,
): List<StudioMediaUi> =
    (1..4).map { index ->
        StudioMediaUi(
            id = "$idPrefix-$index",
            localUri = "",
            prompt = prompt,
            mediaType = mediaType,
            createdAt = index.toLong(),
        )
    }

private fun previewLibraryItems(): List<StudioMediaUi> =
    librarySampleItems(
        mediaType = AlbumMediaTypeUi.IMAGE,
        idPrefix = "preview",
        prompt = "Preview",
    )
