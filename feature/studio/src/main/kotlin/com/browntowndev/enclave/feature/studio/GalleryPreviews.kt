package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.config.MediaCapability

@Preview(showBackground = true)
@Composable
private fun GalleryScreenPopulatedPreview() {
    EnclaveTheme(darkTheme = true) {
        GalleryScreen(
            uiState =
                GalleryUiState(
                    albums =
                        listOf(
                            GalleryAlbumUi(
                                id = DEFAULT_GALLERY_ALBUM_ID,
                                name = "Default Album",
                                items = previewGalleryItems(),
                            ),
                            GalleryAlbumUi(
                                id = "album-1",
                                name = "Moodboards",
                                items = emptyList(),
                            ),
                        ),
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
        )
    }
}

internal fun gallerySampleItems(
    mediaType: MediaCapability,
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

private fun previewGalleryItems(): List<StudioMediaUi> =
    gallerySampleItems(
        mediaType = MediaCapability.IMAGE,
        idPrefix = "preview",
        prompt = "Preview",
    )
