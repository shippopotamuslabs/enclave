package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTile
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/** Screenshot goldens for [LibraryPreviewTile] variants (ENC-1089). */
@PreviewTest
@Preview(name = "LibraryPreviewTile Tonal Light", showBackground = true)
@Composable
fun LibraryPreviewTileTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        LibraryPreviewTileSample()
    }
}

@PreviewTest
@Preview(name = "LibraryPreviewTile Tonal Dark", showBackground = true)
@Composable
fun LibraryPreviewTileTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        LibraryPreviewTileSample()
    }
}

@Composable
private fun LibraryPreviewTileSample() {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LibraryPreviewTile(
            previewUri = null,
            badgeLabel = "PDF",
            tileIcon = LibraryPreviewTileIcon.DOCUMENT,
            modifier = Modifier.size(56.dp, 76.dp),
        )
        LibraryPreviewTile(
            previewUri = null,
            badgeLabel = "MD",
            tileIcon = LibraryPreviewTileIcon.TEXT,
            excerpt = "Sync fixes and cache notes for files.",
            modifier = Modifier.size(56.dp, 76.dp),
        )
        LibraryPreviewTile(
            previewUri = null,
            badgeLabel = "XLSX",
            tileIcon = LibraryPreviewTileIcon.DOCUMENT,
            modifier = Modifier.size(56.dp, 76.dp),
        )
    }
}
