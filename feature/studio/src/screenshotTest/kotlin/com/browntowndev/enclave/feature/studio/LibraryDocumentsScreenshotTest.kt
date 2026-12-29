package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon
import com.browntowndev.enclave.core.ui.testing.rememberPreviewImageLoader
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

private fun doc(
    id: String,
    title: String,
    metaLine: String,
    hasPreview: Boolean = false,
    badge: String = "PDF",
    icon: LibraryPreviewTileIcon = LibraryPreviewTileIcon.DOCUMENT,
    pinned: Boolean = false,
    interactive: Boolean = false,
    excerpt: String? = null,
    scale: ContentScale = ContentScale.Crop,
    folderId: String? = null,
    mime: String = "application/pdf",
) = LibraryDocumentUi(
    id = id,
    title = title,
    metaLine = metaLine,
    previewUri = if (hasPreview) "file:///preview-$id.png" else null,
    badgeLabel = badge,
    tileIcon = icon,
    excerpt = excerpt,
    contentScale = scale,
    pinnedInLibrary = pinned,
    isInteractiveHtml = interactive,
    mimeType = mime,
    folderId = folderId,
)

private fun gridState() =
    LibraryDocumentsUiState(
        folders =
            listOf(
                LibraryFolderUi(id = "f1", name = "Work", itemCount = 3),
                LibraryFolderUi(id = "f2", name = "Home", itemCount = 1),
            ),
        pinnedItems =
            listOf(doc("p1", "Quarterly Plan.pdf", "PDF · 212 KB · Edited 2h ago", true, pinned = true, scale = ContentScale.Fit)),
        items =
            listOf(
                doc("a", "Living Playbook.html", "HTML · Edited 1d ago", true, badge = "HTML", icon = LibraryPreviewTileIcon.WEB, interactive = true, scale = ContentScale.Fit),
                doc("b", "Budget.xlsx", "XLSX · 48 KB · Edited 3d ago", badge = "XLSX", icon = LibraryPreviewTileIcon.DOCUMENT),
            ),
        isLoading = false,
    )

private fun listState() =
    LibraryDocumentsUiState(
        pinnedItems =
            listOf(
                doc("a", "Quarterly Plan.pdf", "PDF · 212 KB · Edited 2h ago", true, pinned = true, scale = ContentScale.Fit),
            ),
        items =
            listOf(
                doc("b", "Living Playbook.html", "HTML · Edited 1d ago", true, badge = "HTML", icon = LibraryPreviewTileIcon.WEB, interactive = true, scale = ContentScale.Fit),
                doc("c", "Release Notes.md", "MD · 12 KB · Edited 4d ago", badge = "MD", icon = LibraryPreviewTileIcon.TEXT, excerpt = "Highlights ship in 2.4."),
            ),
        layout = LibraryDocumentLayout.LIST,
        isLoading = false,
    )

private fun folderState() =
    LibraryDocumentsUiState(
        selectedFolderId = "f1",
        selectedFolderName = "Work",
        items =
            listOf(
                doc("a", "Contract.pdf", "PDF · 96 KB · Edited 5h ago", true, folderId = "f1", scale = ContentScale.Fit),
                doc("b", "Invoice.pdf", "PDF · 31 KB · Edited 1d ago", true, folderId = "f1", scale = ContentScale.Fit),
            ),
        isLoading = false,
    )

private fun selectState() =
    gridState().copy(
        pinnedItems = emptyList(),
        folders = emptyList(),
        items =
            listOf(
                doc("a", "Quarterly Plan.pdf", "PDF · 212 KB · Edited 2h ago", true, scale = ContentScale.Fit),
                doc("b", "Budget.xlsx", "XLSX · 48 KB · Edited 3d ago", badge = "XLSX", icon = LibraryPreviewTileIcon.DOCUMENT),
            ),
        isSelectionMode = true,
        selectedIds = setOf("a"),
    )

@Composable
private fun DocumentsScene(state: LibraryDocumentsUiState) {
    rememberPreviewImageLoader()
    Box(modifier = Modifier.size(360.dp, 800.dp)) {
        LibraryDocumentsContent(
            state = state,
            callbacks = LibraryDocumentsCallbacks(),
            onDocumentClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "LibraryDocuments Grid Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentsGridLightPreview() {
    EnclaveTheme(darkTheme = false) { DocumentsScene(gridState()) }
}

@PreviewTest
@Preview(name = "LibraryDocuments Grid Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentsGridDarkPreview() {
    EnclaveTheme(darkTheme = true) { DocumentsScene(gridState()) }
}

@PreviewTest
@Preview(name = "LibraryDocuments List Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentsListLightPreview() {
    EnclaveTheme(darkTheme = false) { DocumentsScene(listState()) }
}

@PreviewTest
@Preview(name = "LibraryDocuments List Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentsListDarkPreview() {
    EnclaveTheme(darkTheme = true) { DocumentsScene(listState()) }
}

@PreviewTest
@Preview(name = "LibraryDocuments Folder Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentsFolderLightPreview() {
    EnclaveTheme(darkTheme = false) { DocumentsScene(folderState()) }
}

@PreviewTest
@Preview(name = "LibraryDocuments Folder Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentsFolderDarkPreview() {
    EnclaveTheme(darkTheme = true) { DocumentsScene(folderState()) }
}

@PreviewTest
@Preview(name = "LibraryDocuments Empty Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentsEmptyLightPreview() {
    EnclaveTheme(darkTheme = false) { DocumentsScene(LibraryDocumentsUiState(isLoading = false)) }
}

@PreviewTest
@Preview(name = "LibraryDocuments Empty Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentsEmptyDarkPreview() {
    EnclaveTheme(darkTheme = true) { DocumentsScene(LibraryDocumentsUiState(isLoading = false)) }
}

@PreviewTest
@Preview(name = "LibraryDocuments Select Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentsSelectLightPreview() {
    EnclaveTheme(darkTheme = false) { DocumentsScene(selectState()) }
}

@PreviewTest
@Preview(name = "LibraryDocuments Select Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentsSelectDarkPreview() {
    EnclaveTheme(darkTheme = true) { DocumentsScene(selectState()) }
}

private fun pinnedState() =
    LibraryDocumentsUiState(
        pinnedItems =
            listOf(
                doc("p1", "Quarterly Plan.pdf", "PDF · 212 KB · Edited 2h ago", true, pinned = true, scale = ContentScale.Fit),
                doc("p2", "Board Deck.pptx", "PPTX · 1.1 MB · Edited 1d ago", true, badge = "PPTX", pinned = true, scale = ContentScale.Fit),
            ),
        items =
            listOf(
                doc("a", "Release Notes.md", "MD · 12 KB · Edited 4d ago", badge = "MD", icon = LibraryPreviewTileIcon.TEXT, excerpt = "Highlights ship in 2.4."),
            ),
        isLoading = false,
    )

@PreviewTest
@Preview(name = "LibraryDocuments Pinned Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentsPinnedLightPreview() {
    EnclaveTheme(darkTheme = false) { DocumentsScene(pinnedState()) }
}

@PreviewTest
@Preview(name = "LibraryDocuments Pinned Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentsPinnedDarkPreview() {
    EnclaveTheme(darkTheme = true) { DocumentsScene(pinnedState()) }
}

private fun textFamiliesState() =
    LibraryDocumentsUiState(
        items =
            listOf(
                doc(
                    "md",
                    "Release Notes.md",
                    "MD · 12 KB · Edited 4d ago",
                    badge = "MD",
                    icon = LibraryPreviewTileIcon.TEXT,
                    excerpt = "# Highlights ship in 2.4\n\nCsv exports now keep column order.\nSync fixes ride along.",
                    mime = "text/markdown",
                ),
                doc(
                    "txt",
                    "Shopping List.txt",
                    "TXT · 1 KB · Edited 1d ago",
                    badge = "TXT",
                    icon = LibraryPreviewTileIcon.TEXT,
                    excerpt = "Groceries\n\nOat milk\nCoffee beans\nDish soap",
                    mime = "text/plain",
                ),
                doc(
                    "csv",
                    "Q3 Receipts.csv",
                    "CSV · 48 KB · Edited 3d ago",
                    badge = "CSV",
                    icon = LibraryPreviewTileIcon.TEXT,
                    excerpt = "item,total,date,store\nFlight,412.50,2026-09-02,SkyAir\nHotel,388.00,2026-09-03,Pine Inn",
                    mime = "text/csv",
                ),
                doc(
                    "json",
                    "Settings.json",
                    "JSON · 2 KB · Edited 2h ago",
                    badge = "JSON",
                    icon = LibraryPreviewTileIcon.TEXT,
                    excerpt = "{\n  \"theme\": \"tonal\",\n  \"sync\": true\n}",
                    mime = "application/json",
                ),
            ),
        isLoading = false,
    )

@PreviewTest
@Preview(name = "LibraryDocuments TextFamilies Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentsTextFamiliesLightPreview() {
    EnclaveTheme(darkTheme = false) { DocumentsScene(textFamiliesState()) }
}

@PreviewTest
@Preview(name = "LibraryDocuments TextFamilies Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentsTextFamiliesDarkPreview() {
    EnclaveTheme(darkTheme = true) { DocumentsScene(textFamiliesState()) }
}

private fun thumbFamiliesState() =
    LibraryDocumentsUiState(
        items =
            listOf(
                doc(
                    "txt",
                    "Shopping List.txt",
                    "TXT · 1 KB · Edited 1d ago",
                    badge = "TXT",
                    icon = LibraryPreviewTileIcon.TEXT,
                    excerpt = "Groceries\n\nOat milk\nCoffee beans\nDish soap",
                    mime = "text/plain",
                ),
                doc(
                    "csv",
                    "Q3 Receipts.csv",
                    "CSV · 48 KB · Edited 3d ago",
                    badge = "CSV",
                    icon = LibraryPreviewTileIcon.TEXT,
                    excerpt = "item,total,date,store\nFlight,412.50,2026-09-02,SkyAir",
                    mime = "text/csv",
                ),
                doc(
                    "json",
                    "Settings.json",
                    "JSON · 2 KB · Edited 2h ago",
                    badge = "JSON",
                    icon = LibraryPreviewTileIcon.TEXT,
                    excerpt = "{\n  \"theme\": \"tonal\",\n  \"sync\": true\n}",
                    mime = "application/json",
                ),
            ),
        layout = LibraryDocumentLayout.LIST,
        isLoading = false,
    )

@PreviewTest
@Preview(name = "LibraryDocuments ThumbFamilies Tonal Light", showBackground = true)
@Composable
fun LibraryDocumentsThumbFamiliesLightPreview() {
    EnclaveTheme(darkTheme = false) { DocumentsScene(thumbFamiliesState()) }
}

@PreviewTest
@Preview(name = "LibraryDocuments ThumbFamilies Tonal Dark", showBackground = true)
@Composable
fun LibraryDocumentsThumbFamiliesDarkPreview() {
    EnclaveTheme(darkTheme = true) { DocumentsScene(thumbFamiliesState()) }
}
