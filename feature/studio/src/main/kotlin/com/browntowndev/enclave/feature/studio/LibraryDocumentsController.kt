package com.browntowndev.enclave.feature.studio

import androidx.compose.ui.layout.ContentScale
import com.browntowndev.enclave.core.ui.component.libraryMetaLine
import com.browntowndev.enclave.core.ui.component.libraryPreviewBadgeLabelFor
import com.browntowndev.enclave.core.ui.component.libraryPreviewTileIconFor
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryPreviewKind
import com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.application.usecase.library.ShareLibraryDocumentInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Documents segment state owner (ENC-1086): observes documents and folders,
 * applies sort, folder, layout, and selection choices. Mutations live in
 * [LibraryDocumentMutations]; the ViewModel only merges [state] into its UI
 * state so its own function budget stays intact.
 */
class LibraryDocumentsController(
    private val scope: CoroutineScope,
    private val deps: LibraryDocumentDeps,
    private val actionDeps: LibraryDocumentActionDeps,
    private val errorHandler: ViewModelErrorHandler,
) {
    private val sortFlow = MutableStateFlow(LibraryDocumentSort.LAST_OPENED)
    private val layoutFlow = MutableStateFlow(LibraryDocumentLayout.GRID)
    private val folderIdFlow = MutableStateFlow<String?>(null)
    private val selectionModeFlow = MutableStateFlow(false)
    private val selectedIdsFlow = MutableStateFlow<Set<String>>(emptySet())
    private val loadedFlow = MutableStateFlow(false)

    val mutations: LibraryDocumentMutations =
        LibraryDocumentMutations(
            scope = scope,
            deps = deps,
            actionDeps = actionDeps,
            errorHandler = errorHandler,
            selection =
                DocumentSelectionState(
                    selectedIdsFlow = selectedIdsFlow,
                    folderIdFlow = folderIdFlow,
                    clearSelection = { clearSelection() },
                ),
        )

    val state: StateFlow<LibraryDocumentsUiState> =
        combine(
            combine(
                deps.observeLibraryItems(LibrarySegment.DOCUMENTS).onEach { loadedFlow.value = true },
                deps.observeLibraryFolders(LibrarySegment.DOCUMENTS),
                sortFlow,
                folderIdFlow,
            ) { items, folders, sort, folderId ->
                buildDocumentsState(items, folders, sort, folderId)
            },
            combine(layoutFlow, selectionModeFlow, selectedIdsFlow, loadedFlow) { layout, mode, selected, loaded ->
                SegmentChrome(layout, mode, selected, loaded)
            },
        ) { documents, chrome ->
            documents.copy(
                layout = chrome.layout,
                isSelectionMode = chrome.isSelectionMode,
                selectedIds = chrome.selectedIds,
                isLoading = !chrome.loaded,
            )
        }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), LibraryDocumentsUiState())

    private data class SegmentChrome(
        val layout: LibraryDocumentLayout,
        val isSelectionMode: Boolean,
        val selectedIds: Set<String>,
        val loaded: Boolean,
    )

    private fun buildDocumentsState(
        items: List<LibraryItem>,
        folders: List<com.browntowndev.enclave.domain.model.library.LibraryFolder>,
        sort: LibraryDocumentSort,
        folderId: String?,
    ): LibraryDocumentsUiState {
        val sorted = items.sortedWith(itemComparator(sort))
        val folderUis =
            folders
                .sortedBy { it.name.lowercase() }
                .map { folder ->
                    LibraryFolderUi(
                        id = folder.id,
                        name = folder.name,
                        itemCount = items.count { it.folderId == folder.id },
                    )
                }
        val now = actionDeps.clock.currentTimeMillis()
        return if (folderId == null) {
            LibraryDocumentsUiState(
                folders = folderUis,
                pinnedItems = sorted.filter { it.folderId == null && it.pinnedInLibrary }.map { it.toDocumentUi(now) },
                items = sorted.filter { it.folderId == null && !it.pinnedInLibrary }.map { it.toDocumentUi(now) },
                sort = sort,
                selectedFolderId = null,
            )
        } else {
            LibraryDocumentsUiState(
                folders = folderUis,
                pinnedItems = emptyList(),
                items = sorted.filter { it.folderId == folderId }.map { it.toDocumentUi(now) },
                sort = sort,
                selectedFolderId = folderId,
                selectedFolderName = folders.firstOrNull { it.id == folderId }?.name,
            )
        }
    }

    private fun itemComparator(sort: LibraryDocumentSort) =
        when (sort) {
            LibraryDocumentSort.LAST_OPENED ->
                compareByDescending<LibraryItem> { it.lastOpenedAt ?: Long.MIN_VALUE }
                    .thenByDescending { it.modifiedAt }
            LibraryDocumentSort.LAST_MODIFIED -> compareByDescending { it.modifiedAt }
            LibraryDocumentSort.LAST_CREATED -> compareByDescending { it.createdAt }
            LibraryDocumentSort.TITLE -> compareBy { it.title.lowercase() }
        }

    fun onSortSelected(sort: LibraryDocumentSort) {
        sortFlow.value = sort
    }

    fun onLayoutToggled() {
        layoutFlow.update { if (it == LibraryDocumentLayout.GRID) LibraryDocumentLayout.LIST else LibraryDocumentLayout.GRID }
    }

    fun onFolderSelected(folderId: String?) {
        folderIdFlow.value = folderId
        clearSelection()
    }

    fun enterSelectionMode() {
        selectionModeFlow.value = true
    }

    fun toggleSelected(itemId: String) {
        selectionModeFlow.value = true
        selectedIdsFlow.update { current ->
            if (itemId in current) current - itemId else current + itemId
        }
    }

    fun clearSelection() {
        selectedIdsFlow.value = emptySet()
        selectionModeFlow.value = false
    }
}

/** Documents mutations (ENC-1086): folders, pin, bulk move/share/delete, opened stamps. */
/** Shared selection flows between the controller and mutations (ENC-1086). */
class DocumentSelectionState(
    val selectedIdsFlow: MutableStateFlow<Set<String>>,
    val folderIdFlow: MutableStateFlow<String?>,
    val clearSelection: () -> Unit,
)

class LibraryDocumentMutations(
    private val scope: CoroutineScope,
    private val deps: LibraryDocumentDeps,
    private val actionDeps: LibraryDocumentActionDeps,
    private val errorHandler: ViewModelErrorHandler,
    private val selection: DocumentSelectionState,
) {
    private val selectedIdsFlow: MutableStateFlow<Set<String>> get() = selection.selectedIdsFlow
    private val folderIdFlow: MutableStateFlow<String?> get() = selection.folderIdFlow
    private val clearSelection: () -> Unit get() = selection.clearSelection
    fun createFolder(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        scope.launchHandled("createDocumentFolder", trimmed) {
            deps.createLibraryFolder(trimmed, LibrarySegment.DOCUMENTS)
        }
    }

    fun renameFolder(
        folderId: String,
        name: String,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        scope.launchHandled("renameDocumentFolder", folderId) {
            deps.renameLibraryFolder(folderId, trimmed)
        }
    }

    fun deleteFolder(folderId: String) {
        scope.launchHandled("deleteDocumentFolder", folderId) {
            deps.deleteLibraryFolder(folderId)
            if (folderIdFlow.value == folderId) folderIdFlow.value = null
        }
    }

    fun togglePinned(
        itemId: String,
        pinned: Boolean,
    ) {
        scope.launchHandled("toggleDocumentPinned", itemId) {
            actionDeps.setLibraryItemPinned(itemId, pinned)
        }
    }

    fun recordOpened(itemId: String) {
        scope.launchHandled("recordDocumentOpened", itemId) {
            actionDeps.recordLibraryItemOpened(itemId)
        }
    }

    fun moveSelected(targetFolderId: String?) {
        val ids = selectedIdsFlow.value.toList()
        if (ids.isEmpty()) return
        scope.launchHandled("moveSelectedDocuments", ids.joinToString()) {
            deps.moveLibraryItemsToFolder(ids, LibrarySegment.DOCUMENTS, targetFolderId)
        }
        clearSelection()
    }

    fun deleteSelected() {
        deleteItems(selectedIdsFlow.value.toList())
        clearSelection()
    }

    fun deleteItems(ids: List<String>) {
        if (ids.isEmpty()) return
        scope.launchHandled("deleteSelectedDocuments", ids.joinToString()) {
            actionDeps.deleteLibraryItems(ids)
        }
    }

    fun shareItems(items: List<LibraryDocumentUi>) {
        scope.launchHandled("shareSelectedDocuments", items.map { it.id }.joinToString()) {
            actionDeps.shareLibraryDocuments(
                items.map { item ->
                    ShareLibraryDocumentInput(
                        itemId = item.id,
                        fileName = item.shareFileName(),
                        mimeType = item.mimeType,
                    )
                },
            )
        }
        clearSelection()
    }

    private fun CoroutineScope.launchHandled(
        operation: String,
        subject: String,
        block: suspend () -> Unit,
    ) {
        launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorHandler.handleStudioFailure(
                    operationName = operation,
                    userMessage = "",
                    cause = e,
                    devMessage = "$operation failed for $subject",
                )
            }
        }
    }
}

private fun LibraryDocumentUi.shareFileName(): String {
    if (title.contains('.')) return title
    val extension = badgeLabel.lowercase()
    return if (extension.isEmpty()) title else "$title.$extension"
}

/** Maps a stored document to its segment card row (ENC-1086). */
internal fun LibraryItem.toDocumentUi(nowMillis: Long): LibraryDocumentUi {
    val kind = LibraryPreviewPolicy.kindFor(this, hasSidecarPreview = false)
    return LibraryDocumentUi(
        id = id,
        title = title,
        metaLine =
            libraryMetaLine(
                badgeLabel = libraryPreviewBadgeLabelFor(mimeType),
                sizeBytes = sizeBytes,
                modifiedAtMillis = modifiedAt,
                nowMillis = nowMillis,
            ),
        previewUri = previewUri,
        badgeLabel = libraryPreviewBadgeLabelFor(mimeType),
        tileIcon = libraryPreviewTileIconFor(mimeType),
        excerpt = if (previewUri == null) extractedText else null,
        contentScale =
            if (kind == LibraryPreviewKind.PDF_PAGE || kind == LibraryPreviewKind.HTML_SNAPSHOT) {
                ContentScale.Fit
            } else {
                ContentScale.Crop
            },
        pinnedInLibrary = pinnedInLibrary,
        isInteractiveHtml = isInteractiveHtml,
        mimeType = mimeType,
        folderId = folderId,
    )
}
