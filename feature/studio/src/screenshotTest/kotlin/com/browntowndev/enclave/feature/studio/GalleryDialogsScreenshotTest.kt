package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.dialog.AddAlbumDialog
import com.browntowndev.enclave.core.ui.component.dialog.RenameAlbumDialog
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * Both-family goldens for the gallery album dialogs (ENC-446): create and
 * rename on the ENC-443 spec chrome from :core:ui, plus the delete-media
 * and delete-albums confirmations, which now carry the same spec chrome
 * (panel shape, raised surface, primary/muted content colors). Dialogs
 * record live in the preview harness per the ENC-443 precedent.
 */
@Composable
private fun DialogPlate(content: @Composable () -> Unit) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        content()
    }
}

@PreviewTest
@Preview(name = "GalleryAddAlbum Tonal Light", showBackground = true)
@Composable
fun GalleryAddAlbumTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DialogPlate { AddAlbumDialog(onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "GalleryAddAlbum Tonal Dark", showBackground = true)
@Composable
fun GalleryAddAlbumTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DialogPlate { AddAlbumDialog(onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "GalleryAddAlbum Neo Light", showBackground = true)
@Composable
fun GalleryAddAlbumNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DialogPlate { AddAlbumDialog(onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "GalleryAddAlbum Neo Dark", showBackground = true)
@Composable
fun GalleryAddAlbumNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DialogPlate { AddAlbumDialog(onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "GalleryRenameAlbum Tonal Light", showBackground = true)
@Composable
fun GalleryRenameAlbumTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DialogPlate {
            RenameAlbumDialog(currentName = "Moodboards", onDismiss = {}, onConfirm = {})
        }
    }
}

@PreviewTest
@Preview(name = "GalleryRenameAlbum Tonal Dark", showBackground = true)
@Composable
fun GalleryRenameAlbumTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DialogPlate {
            RenameAlbumDialog(currentName = "Moodboards", onDismiss = {}, onConfirm = {})
        }
    }
}

@PreviewTest
@Preview(name = "GalleryRenameAlbum Neo Light", showBackground = true)
@Composable
fun GalleryRenameAlbumNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DialogPlate {
            RenameAlbumDialog(currentName = "Moodboards", onDismiss = {}, onConfirm = {})
        }
    }
}

@PreviewTest
@Preview(name = "GalleryRenameAlbum Neo Dark", showBackground = true)
@Composable
fun GalleryRenameAlbumNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DialogPlate {
            RenameAlbumDialog(currentName = "Moodboards", onDismiss = {}, onConfirm = {})
        }
    }
}

@PreviewTest
@Preview(name = "GalleryDeleteMedia Tonal Light", showBackground = true)
@Composable
fun GalleryDeleteMediaTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DialogPlate { DeleteDialog(itemCount = 3, onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "GalleryDeleteMedia Tonal Dark", showBackground = true)
@Composable
fun GalleryDeleteMediaTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DialogPlate { DeleteDialog(itemCount = 3, onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "GalleryDeleteMedia Neo Light", showBackground = true)
@Composable
fun GalleryDeleteMediaNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DialogPlate { DeleteDialog(itemCount = 3, onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "GalleryDeleteMedia Neo Dark", showBackground = true)
@Composable
fun GalleryDeleteMediaNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DialogPlate { DeleteDialog(itemCount = 3, onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "GalleryDeleteAlbums Tonal Light", showBackground = true)
@Composable
fun GalleryDeleteAlbumsTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DialogPlate { DeleteAlbumsDialog(itemCount = 2, onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "GalleryDeleteAlbums Tonal Dark", showBackground = true)
@Composable
fun GalleryDeleteAlbumsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DialogPlate { DeleteAlbumsDialog(itemCount = 2, onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "GalleryDeleteAlbums Neo Light", showBackground = true)
@Composable
fun GalleryDeleteAlbumsNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DialogPlate { DeleteAlbumsDialog(itemCount = 2, onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "GalleryDeleteAlbums Neo Dark", showBackground = true)
@Composable
fun GalleryDeleteAlbumsNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DialogPlate { DeleteAlbumsDialog(itemCount = 2, onDismiss = {}, onConfirm = {}) }
    }
}
