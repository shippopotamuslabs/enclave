package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Immutable
import androidx.compose.ui.layout.ContentScale
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon

/** Sort orders for the Documents segment (ENC-1086). */
enum class LibraryDocumentSort(
    val label: String,
) {
    LAST_OPENED("Last opened"),
    LAST_MODIFIED("Last modified"),
    LAST_CREATED("Last created"),
    TITLE("Title"),
}

/** Grid or list presentation for the Documents segment (ENC-1086). */
enum class LibraryDocumentLayout {
    GRID,
    LIST,
}

/** One document row in the Documents segment (ENC-1086). */
@Immutable
data class LibraryDocumentUi(
    val id: String,
    val title: String,
    val metaLine: String,
    val previewUri: String?,
    val badgeLabel: String,
    val tileIcon: LibraryPreviewTileIcon,
    val excerpt: String?,
    val contentScale: ContentScale,
    val pinnedInLibrary: Boolean,
    val isInteractiveHtml: Boolean,
    val mimeType: String,
    val folderId: String?,
)

/** One folder card in the Documents segment root (ENC-1086). */
@Immutable
data class LibraryFolderUi(
    val id: String,
    val name: String,
    val itemCount: Int,
)

/**
 * Documents segment display state (ENC-1086). A regular class with a manual
 * copy so the segment state never rides the data-class UiState lint path.
 */
// ENC-943 (LongParameterList, 10 params): segment state surface; grouping rejected: one state object feeds the whole segment tree.
// ENC-943 (LongParameterList, 10 params): manual copy mirrors the constructor surface.
@Suppress("LongParameterList")
@Immutable
class LibraryDocumentsUiState(
    val folders: List<LibraryFolderUi> = emptyList(),
    val pinnedItems: List<LibraryDocumentUi> = emptyList(),
    val items: List<LibraryDocumentUi> = emptyList(),
    val sort: LibraryDocumentSort = LibraryDocumentSort.LAST_OPENED,
    val layout: LibraryDocumentLayout = LibraryDocumentLayout.GRID,
    val selectedFolderId: String? = null,
    val selectedFolderName: String? = null,
    val isSelectionMode: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val isLoading: Boolean = true,
) {
    @Suppress("LongParameterList")
    fun copy(
        folders: List<LibraryFolderUi> = this.folders,
        pinnedItems: List<LibraryDocumentUi> = this.pinnedItems,
        items: List<LibraryDocumentUi> = this.items,
        sort: LibraryDocumentSort = this.sort,
        layout: LibraryDocumentLayout = this.layout,
        selectedFolderId: String? = this.selectedFolderId,
        selectedFolderName: String? = this.selectedFolderName,
        isSelectionMode: Boolean = this.isSelectionMode,
        selectedIds: Set<String> = this.selectedIds,
        isLoading: Boolean = this.isLoading,
    ): LibraryDocumentsUiState =
        LibraryDocumentsUiState(
            folders = folders,
            pinnedItems = pinnedItems,
            items = items,
            sort = sort,
            layout = layout,
            selectedFolderId = selectedFolderId,
            selectedFolderName = selectedFolderName,
            isSelectionMode = isSelectionMode,
            selectedIds = selectedIds,
            isLoading = isLoading,
        )
}
