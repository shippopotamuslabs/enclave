package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon
import com.browntowndev.enclave.core.ui.component.LibrarySquarePreviewCard
import com.browntowndev.enclave.core.ui.component.LibrarySquarePreviewCardState
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.testing.rememberPreviewImageLoader

/** Square preview card at chat width and grid-cell width, light and dark (ENC-1277). */
@PreviewTest
@Preview(name = "SquareCard Chat Width Light", showBackground = true)
@Composable
fun SquareCardChatWidthLightPreview() {
    EnclaveTheme(darkTheme = false) { ChatWidthScene() }
}

@PreviewTest
@Preview(name = "SquareCard Chat Width Dark", showBackground = true)
@Composable
fun SquareCardChatWidthDarkPreview() {
    EnclaveTheme(darkTheme = true) { ChatWidthScene() }
}

@PreviewTest
@Preview(name = "SquareCard Grid States Light", showBackground = true)
@Composable
fun SquareCardGridStatesLightPreview() {
    EnclaveTheme(darkTheme = false) { GridStatesScene() }
}

@PreviewTest
@Preview(name = "SquareCard Grid States Dark", showBackground = true)
@Composable
fun SquareCardGridStatesDarkPreview() {
    EnclaveTheme(darkTheme = true) { GridStatesScene() }
}

@PreviewTest
@Preview(name = "SquareCard Grid Fallbacks Light", showBackground = true)
@Composable
fun SquareCardGridFallbacksLightPreview() {
    EnclaveTheme(darkTheme = false) { GridFallbacksScene() }
}

@PreviewTest
@Preview(name = "SquareCard Grid Fallbacks Dark", showBackground = true)
@Composable
fun SquareCardGridFallbacksDarkPreview() {
    EnclaveTheme(darkTheme = true) { GridFallbacksScene() }
}

@Composable
private fun ChatWidthScene() {
    rememberPreviewImageLoader()
    Column(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp)) {
        LibrarySquarePreviewCard(
            state =
                LibrarySquarePreviewCardState(
                    title = "Budget Report",
                    metaLine = "PDF \u00B7 212 KB \u00B7 Edited 2h ago",
                    previewUri = "file:///preview/pdf.png",
                    badgeLabel = "PDF",
                    tileIcon = LibraryPreviewTileIcon.DOCUMENT,
                    contentScale = ContentScale.Fit,
                ),
            onClick = {},
            modifier = Modifier.width(360.dp),
        )
    }
}

@Composable
private fun GridStatesScene() {
    rememberPreviewImageLoader()
    Row(
        modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GridCard(
            LibrarySquarePreviewCardState(
                title = "Living Dashboard",
                metaLine = "HTML \u00B7 48 KB \u00B7 Edited 1d ago",
                previewUri = "file:///preview/html.png",
                badgeLabel = "HTML",
                tileIcon = LibraryPreviewTileIcon.WEB,
                contentScale = ContentScale.Fit,
            ),
        )
        GridCard(
            LibrarySquarePreviewCardState(
                title = "Sketch",
                metaLine = "IMG \u00B7 1.2 MB \u00B7 Edited 3d ago",
                previewUri = "file:///preview/img.png",
                badgeLabel = "IMG",
                tileIcon = LibraryPreviewTileIcon.IMAGE,
            ),
        )
    }
}

@Composable
private fun GridFallbacksScene() {
    rememberPreviewImageLoader()
    Row(
        modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GridCard(
            LibrarySquarePreviewCardState(
                title = "Contract Draft",
                metaLine = "DOCX \u00B7 96 KB \u00B7 Edited 5m ago",
                previewUri = null,
                badgeLabel = "DOCX",
                tileIcon = LibraryPreviewTileIcon.DOCUMENT,
            ),
        )
        GridCard(
            LibrarySquarePreviewCardState(
                title = "Release Notes",
                metaLine = "MD \u00B7 12 KB \u00B7 Edited 1h ago",
                previewUri = null,
                badgeLabel = "MD",
                tileIcon = LibraryPreviewTileIcon.TEXT,
                excerpt = "Sync fixes and cache notes for files shipped today.",
            ),
        )
    }
}

@Composable
private fun GridCard(state: LibrarySquarePreviewCardState) {
    LibrarySquarePreviewCard(
        state = state,
        onClick = {},
        modifier = Modifier.width(170.dp),
    )
}
