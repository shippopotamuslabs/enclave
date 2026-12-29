package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.LibraryDocumentListRow
import com.browntowndev.enclave.core.ui.component.LibraryDocumentListRowState
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.library.LibraryTextFamily

/** Documents list row states, light and dark (ENC-1095 F8). */
@PreviewTest
@Preview(name = "DocListRow States Light", showBackground = true)
@Composable
fun DocListRowStatesLightPreview() {
    EnclaveTheme(darkTheme = false) { DocListRowScene() }
}

@PreviewTest
@Preview(name = "DocListRow States Dark", showBackground = true)
@Composable
fun DocListRowStatesDarkPreview() {
    EnclaveTheme(darkTheme = true) { DocListRowScene() }
}

@Composable
private fun DocListRowScene() {
    Column(
        modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LibraryDocumentListRow(
            state =
                LibraryDocumentListRowState(
                    title = "Quarterly report.pdf",
                    metaLine = "PDF · 1.2 MB · Today",
                    previewUri = null,
                    badgeLabel = "PDF",
                    tileIcon = LibraryPreviewTileIcon.DOCUMENT,
                    excerpt = null,
                    contentScale = ContentScale.Fit,
                    textFamily = LibraryTextFamily.OTHER,
                    showPinBadge = false,
                    isInteractiveHtml = false,
                ),
            onClick = {},
        )
        LibraryDocumentListRow(
            state =
                LibraryDocumentListRowState(
                    title = "Pinned plan.docx",
                    metaLine = "DOCX · 84 KB · Yesterday",
                    previewUri = null,
                    badgeLabel = "DOCX",
                    tileIcon = LibraryPreviewTileIcon.DOCUMENT,
                    excerpt = null,
                    contentScale = ContentScale.Crop,
                    textFamily = LibraryTextFamily.OTHER,
                    showPinBadge = true,
                    isInteractiveHtml = false,
                ),
            onClick = {},
        )
        LibraryDocumentListRow(
            state =
                LibraryDocumentListRowState(
                    title = "Interactive page.html",
                    metaLine = "HTML · 12 KB · Mon",
                    previewUri = null,
                    badgeLabel = "HTML",
                    tileIcon = LibraryPreviewTileIcon.DOCUMENT,
                    excerpt = null,
                    contentScale = ContentScale.Fit,
                    textFamily = LibraryTextFamily.OTHER,
                    showPinBadge = false,
                    isInteractiveHtml = true,
                ),
            onClick = {},
        )
        LibraryDocumentListRow(
            state =
                LibraryDocumentListRowState(
                    title = "Selected notes.md",
                    metaLine = "MD · 4 KB · Mon",
                    previewUri = null,
                    badgeLabel = "MD",
                    tileIcon = LibraryPreviewTileIcon.DOCUMENT,
                    excerpt = null,
                    contentScale = ContentScale.Crop,
                    textFamily = LibraryTextFamily.OTHER,
                    showPinBadge = false,
                    isInteractiveHtml = false,
                    selected = true,
                ),
            onClick = {},
        )
    }
}
