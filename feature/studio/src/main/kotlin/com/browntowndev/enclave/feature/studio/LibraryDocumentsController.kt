package com.browntowndev.enclave.feature.studio

import androidx.compose.ui.layout.ContentScale
import com.browntowndev.enclave.core.ui.component.libraryMetaLine
import com.browntowndev.enclave.core.ui.component.libraryPreviewBadgeLabelFor
import com.browntowndev.enclave.core.ui.component.libraryPreviewTileIconFor
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.library.LibraryFolder
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryPreviewKind
import com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.util.Locale

/**
 * Documents segment state owner (ENC-1086): observes documents and folders,
 * applies sort, folder, layout, and selection choices. Mutations live in
 * [LibraryDocumentMutations]; the ViewModel only merges [state] into its UI
 * state so its own function budget stays intact.
 */
class LibraryDocumentsController(
    private val scope: CoroutineScope,
    private val deps: LibraryDocumentsDeps,
    folderActions: LibraryDocumentFolderActions,
    private val itemActions: LibraryDocumentItemActions,
    errorHandler: ViewModelErrorHandler,
) {
    private val sortFlow = MutableStateFlow(LibraryDocumentSort.LAST_OPENED)
    private val layoutFlow = MutableStateFlow(LibraryDocumentLayout.GRID)
    private val folderIdFlow = MutableStateFlow<String?>(null)
    private val selectionModeFlow = MutableStateFlow(false)
    private val selectedIdsFlow = MutableStateFlow<Set<String>>(emptySet())
    private val loadedFlow = MutableStateFlow(false)

    private val selection =
        DocumentSelectionState(
            selectedIdsFlow = selectedIdsFlow,
            folderIdFlow = folderIdFlow,
            clearSelection = { clearSelection() },
        )

    val mutations: LibraryDocumentMutations =
        LibraryDocumentMutations(
            scope = scope,
            folderActions = folderActions,
            itemActions = itemActions,
            errorHandler = errorHandler,
            selection = selection,
            selectedItemsProvider = { selectedDocumentItems() },
        )

    val state: StateFlow<LibraryDocumentsUiState> =
        combine(
            combine(
                deps.observeLibraryItems(LibrarySegment.DOCUMENTS).onEach { loadedFlow.value = true },
                deps.observeLibraryFolders(LibrarySegment.DOCUMENTS),
                sortFlow,
                folderIdFlow,
            ) { items, folders, sort, folderId ->
                selection.prune(items.mapTo(mutableSetOf()) { it.id })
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

    private fun selectedDocumentItems(): List<LibraryDocumentUi> {
        val current = state.value
        return (current.pinnedItems + current.items).filter { it.id in current.selectedIds }
    }

    private fun buildDocumentsState(
        items: List<LibraryItem>,
        folders: List<LibraryFolder>,
        sort: LibraryDocumentSort,
        folderId: String?,
    ): LibraryDocumentsUiState {
        val sorted = items.sortedWith(itemComparator(sort))
        val folderUis =
            folders
                .sortedBy { it.name.lowercase(Locale.ROOT) }
                .map { folder ->
                    LibraryFolderUi(
                        id = folder.id,
                        name = folder.name,
                        itemCount = items.count { it.folderId == folder.id },
                    )
                }
        val now = itemActions.clock.currentTimeMillis()
        val effectiveFolderId = folderId?.takeIf { id -> folders.any { it.id == id } }
        return if (effectiveFolderId == null) {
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
                items = sorted.filter { it.folderId == effectiveFolderId }.map { it.toDocumentUi(now) },
                sort = sort,
                selectedFolderId = effectiveFolderId,
                selectedFolderName = folders.firstOrNull { it.id == effectiveFolderId }?.name,
            )
        }
    }

    private fun itemComparator(sort: LibraryDocumentSort) =
        when (sort) {
            LibraryDocumentSort.LAST_OPENED ->
                compareByDescending<LibraryItem> { it.lastOpenedAt ?: Long.MIN_VALUE }
                    .thenByDescending { it.modifiedAt }
                    .thenBy { it.id }
            LibraryDocumentSort.LAST_MODIFIED ->
                compareByDescending<LibraryItem> { it.modifiedAt }.thenBy { it.id }
            LibraryDocumentSort.LAST_CREATED ->
                compareByDescending<LibraryItem> { it.createdAt }.thenBy { it.id }
            LibraryDocumentSort.TITLE ->
                compareBy<LibraryItem> { it.title.lowercase(Locale.ROOT) }.thenBy { it.id }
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
        val remaining = selection.toggle(itemId)
        selectionModeFlow.value = remaining.isNotEmpty()
    }

    fun clearSelection() {
        selectedIdsFlow.value = emptySet()
        selectionModeFlow.value = false
    }

    /** Wires the segment callbacks to this controller and its mutations (ENC-1086). */
    internal fun toCallbacks(): LibraryDocumentsCallbacks =
        LibraryDocumentsCallbacks().apply {
            onSortSelected = ::onSortSelected
            onLayoutToggled = ::onLayoutToggled
            onFolderSelected = ::onFolderSelected
            onCreateFolder = mutations::createFolder
            onRenameFolder = mutations::renameFolder
            onDeleteFolder = mutations::deleteFolder
            onTogglePin = { item -> mutations.togglePinned(item.id, !item.pinnedInLibrary) }
            onToggleSelected = ::toggleSelected
            onClearSelection = ::clearSelection
            onMoveSelected = { folderId -> mutations.moveItems(selection.selectedIds.toList(), folderId, clearWhenDone = true) }
            onMoveItems = mutations::moveItems
            onDeleteSelected = mutations::deleteSelected
            onShareItems = mutations::shareItems
            onShareSelected = mutations::shareSelected
            onDeleteItems = mutations::deleteItems
            onDocumentClick = { item -> mutations.recordOpened(item.id) }
            onEnterSelection = ::enterSelectionMode
        }
}

/**
 * Selection flows shared by the controller and mutations (ENC-1086).
 * Flows stay private; callers use the function surface.
 */
class DocumentSelectionState(
    private val selectedIdsFlow: MutableStateFlow<Set<String>>,
    private val folderIdFlow: MutableStateFlow<String?>,
    private val clearSelection: () -> Unit,
) {
    val selectedIds: Set<String> get() = selectedIdsFlow.value

    var folderId: String?
        get() = folderIdFlow.value
        set(value) {
            folderIdFlow.value = value
        }

    fun toggle(itemId: String): Set<String> {
        selectedIdsFlow.update { it.toggledMembership(itemId) }
        return selectedIdsFlow.value
    }

    fun prune(validIds: Set<String>) {
        selectedIdsFlow.update { current ->
            val kept = current.intersect(validIds)
            if (kept == current) current else kept
        }
    }

    fun clear() = clearSelection()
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
        excerpt = extractedText,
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

/**
 * System-back routing for the Documents segment (ENC-1086): selection exit
 * first, then folder exit, then the caller's fallback (media back stack).
 */
internal fun documentsBackAction(
    controller: LibraryDocumentsController?,
    documents: LibraryDocumentsUiState,
    fallback: () -> Unit,
): () -> Unit =
    when {
        controller != null && documents.isSelectionMode -> controller::clearSelection
        controller != null && documents.selectedFolderId != null -> ({ controller.onFolderSelected(null) })
        else -> fallback
    }
