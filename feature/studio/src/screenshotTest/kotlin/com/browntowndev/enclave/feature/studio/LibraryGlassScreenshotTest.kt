package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@PreviewTest
@Preview(name = "LibraryMedia Tonal Light", showBackground = true)
@Composable
fun LibraryMediaTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        LibraryGlassScene(selectedSegment = LibrarySegmentUi.MEDIA, isLoading = false, useHost = false)
    }
}

@PreviewTest
@Preview(name = "LibraryMedia Tonal Dark", showBackground = true)
@Composable
fun LibraryMediaTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        LibraryGlassScene(selectedSegment = LibrarySegmentUi.MEDIA, isLoading = false, useHost = false)
    }
}

@PreviewTest
@Preview(name = "LibraryMedia Tonal Glass Light", showBackground = true)
@Composable
fun LibraryMediaTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false) {
        LibraryGlassScene(selectedSegment = LibrarySegmentUi.MEDIA, isLoading = false, useHost = true)
    }
}

@PreviewTest
@Preview(name = "LibraryMedia Tonal Glass Dark", showBackground = true)
@Composable
fun LibraryMediaTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        LibraryGlassScene(selectedSegment = LibrarySegmentUi.MEDIA, isLoading = false, useHost = true)
    }
}

@PreviewTest
@Preview(name = "LibraryDocuments Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentsTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        LibraryGlassScene(selectedSegment = LibrarySegmentUi.DOCUMENTS, isLoading = false, useHost = false)
    }
}

@PreviewTest
@Preview(name = "LibraryDocuments Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        LibraryGlassScene(selectedSegment = LibrarySegmentUi.DOCUMENTS, isLoading = false, useHost = false)
    }
}

@PreviewTest
@Preview(name = "LibraryDocuments Tonal Glass Light", showBackground = true)
@Composable
fun LibraryDocumentsTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false) {
        LibraryGlassScene(selectedSegment = LibrarySegmentUi.DOCUMENTS, isLoading = false, useHost = true)
    }
}

@PreviewTest
@Preview(name = "LibraryDocuments Tonal Glass Dark", showBackground = true)
@Composable
fun LibraryDocumentsTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        LibraryGlassScene(selectedSegment = LibrarySegmentUi.DOCUMENTS, isLoading = false, useHost = true)
    }
}

@PreviewTest
@Preview(name = "LibraryMediaLoading Tonal Light", showBackground = true)
@Composable
fun LibraryMediaLoadingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        LibraryGlassScene(selectedSegment = LibrarySegmentUi.MEDIA, isLoading = true, useHost = false)
    }
}

@PreviewTest
@Preview(name = "LibraryMediaLoading Tonal Dark", showBackground = true)
@Composable
fun LibraryMediaLoadingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        LibraryGlassScene(selectedSegment = LibrarySegmentUi.MEDIA, isLoading = true, useHost = false)
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentsLoading Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentsLoadingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        LibraryGlassScene(selectedSegment = LibrarySegmentUi.DOCUMENTS, isLoading = true, useHost = false)
    }
}

@PreviewTest
@Preview(name = "LibraryDocumentsLoading Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentsLoadingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        LibraryGlassScene(selectedSegment = LibrarySegmentUi.DOCUMENTS, isLoading = true, useHost = false)
    }
}

@Composable
private fun LibraryGlassScene(
    selectedSegment: LibrarySegmentUi,
    isLoading: Boolean,
    useHost: Boolean,
) {
    val screen: @Composable () -> Unit = {
        LibraryScreen(
            uiState =
                LibraryUiState(
                    documents = LibraryDocumentsUiState(isLoading = isLoading),
                    selectedSegment = selectedSegment,
                    albums =
                        if (isLoading) {
                            emptyList()
                        } else {
                            listOf(
                                LibraryAlbumUi(
                                    id = DEFAULT_GALLERY_ALBUM_ID,
                                    name = "Default Album",
                                    items =
                                        librarySampleItems(
                                            mediaType = AlbumMediaTypeUi.MUSIC,
                                            idPrefix = "library-glass-${AlbumMediaTypeUi.MUSIC}",
                                            prompt = "Sample",
                                        ),
                                ),
                                LibraryAlbumUi(
                                    id = "album-images",
                                    name = "Moodboards",
                                    items =
                                        librarySampleItems(
                                            mediaType = AlbumMediaTypeUi.IMAGE,
                                            idPrefix = "library-glass-${AlbumMediaTypeUi.IMAGE}",
                                            prompt = "Sample",
                                        ),
                                ),
                                LibraryAlbumUi(
                                    id = "album-empty",
                                    name = "Ideas",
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
    if (useHost) {
        EnclaveGlassHost { screen() }
    } else {
        screen()
    }
}
