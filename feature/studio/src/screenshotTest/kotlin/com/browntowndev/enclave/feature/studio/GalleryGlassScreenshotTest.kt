package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID

/**
 * Gallery glass goldens (ENC-428), following the ENC-423/425/426 pattern:
 * the Tonal solid pair renders the production `GalleryScreen` with no glass
 * host (in-flow solid bar); the TonalGlass pair wraps the same screen in
 * `EnclaveGlassHost` so `GalleryTopBar` (via `EnclaveAppBarChrome`) glazes
 * over the album grid scrolling beneath it; the Neo pair is hosted too,
 * pinning the spec carve-out (glass disabled, bar opaque, layout in-flow).
 *
 * Robolectric goldens prove tint/translucency, not a real blur of detailed
 * content; the blur itself is exercised on device.
 */
@PreviewTest
@Preview(name = "GalleryGlass Tonal Light", showBackground = true)
@Composable
fun GalleryGlassTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        GalleryGlassScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "GalleryGlass Tonal Dark", showBackground = true)
@Composable
fun GalleryGlassTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        GalleryGlassScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "GalleryGlass Neo Light", showBackground = true)
@Composable
fun GalleryGlassNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        GalleryGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "GalleryGlass Neo Dark", showBackground = true)
@Composable
fun GalleryGlassNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        GalleryGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "GalleryGlass Tonal Glass Light", showBackground = true)
@Composable
fun GalleryGlassTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        GalleryGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "GalleryGlass Tonal Glass Dark", showBackground = true)
@Composable
fun GalleryGlassTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        GalleryGlassScene(useHost = true)
    }
}

@Composable
private fun GalleryGlassScene(useHost: Boolean) {
    val screen: @Composable () -> Unit = {
        GalleryScreen(
            uiState =
                GalleryUiState(
                    albums =
                        listOf(
                            GalleryAlbumUi(
                                id = DEFAULT_GALLERY_ALBUM_ID,
                                name = "Default Album",
                                items =
                                    gallerySampleItems(
                                        mediaType = MediaCapability.MUSIC,
                                        idPrefix = "gallery-glass-${MediaCapability.MUSIC}",
                                        prompt = "Sample",
                                    ),
                            ),
                            GalleryAlbumUi(
                                id = "album-images",
                                name = "Moodboards",
                                items =
                                    gallerySampleItems(
                                        mediaType = MediaCapability.IMAGE,
                                        idPrefix = "gallery-glass-${MediaCapability.IMAGE}",
                                        prompt = "Sample",
                                    ),
                            ),
                            GalleryAlbumUi(
                                id = "album-empty",
                                name = "Ideas",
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
    if (useHost) {
        EnclaveGlassHost { screen() }
    } else {
        screen()
    }
}

