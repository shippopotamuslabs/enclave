package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.dialog.RenameAlbumDialog
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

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
@Preview(name = "LibraryRenameAlbum Tonal Light", showBackground = true)
@Composable
fun LibraryRenameAlbumTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DialogPlate {
            RenameAlbumDialog(currentName = "Moodboards", onDismiss = {}, onConfirm = {})
        }
    }
}

@PreviewTest
@Preview(name = "LibraryRenameAlbum Tonal Dark", showBackground = true)
@Composable
fun LibraryRenameAlbumTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DialogPlate {
            RenameAlbumDialog(currentName = "Moodboards", onDismiss = {}, onConfirm = {})
        }
    }
}

@PreviewTest
@Preview(name = "LibraryDeleteMedia Tonal Light", showBackground = true)
@Composable
fun LibraryDeleteMediaTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DialogPlate { DeleteDialog(itemCount = 3, onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "LibraryDeleteMedia Tonal Dark", showBackground = true)
@Composable
fun LibraryDeleteMediaTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DialogPlate { DeleteDialog(itemCount = 3, onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "LibraryDeleteAlbums Tonal Light", showBackground = true)
@Composable
fun LibraryDeleteAlbumsTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DialogPlate { DeleteAlbumsDialog(itemCount = 2, onDismiss = {}, onConfirm = {}) }
    }
}

@PreviewTest
@Preview(name = "LibraryDeleteAlbums Tonal Dark", showBackground = true)
@Composable
fun LibraryDeleteAlbumsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DialogPlate { DeleteAlbumsDialog(itemCount = 2, onDismiss = {}, onConfirm = {}) }
    }
}
