package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.library.ShareLibraryDocumentInput
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import kotlinx.coroutines.CoroutineScope

/**
 * Documents mutations (ENC-1086): folders, pin, bulk move/share/delete,
 * opened stamps. Bulk actions clear the selection only after the use case
 * succeeds, so a failure keeps the user's selection intact and surfaces a
 * message through the studio error handler.
 */
class LibraryDocumentMutations(
    private val scope: CoroutineScope,
    private val folderActions: LibraryDocumentFolderActions,
    private val itemActions: LibraryDocumentItemActions,
    private val errorHandler: ViewModelErrorHandler,
    private val selection: DocumentSelectionState,
    private val selectedItemsProvider: () -> List<LibraryDocumentUi>,
) {
    fun createFolder(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        scope.launchHandled(errorHandler, "createDocumentFolder", "Could not create the folder.", trimmed) {
            folderActions.createLibraryFolder(trimmed, LibrarySegment.DOCUMENTS)
        }
    }

    fun renameFolder(
        folderId: String,
        name: String,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        scope.launchHandled(errorHandler, "renameDocumentFolder", "Could not rename the folder.", folderId) {
            folderActions.renameLibraryFolder(folderId, trimmed)
        }
    }

    fun deleteFolder(folderId: String) {
        scope.launchHandled(errorHandler, "deleteDocumentFolder", "Could not delete the folder.", folderId) {
            folderActions.deleteLibraryFolder(folderId)
            if (selection.folderId == folderId) selection.folderId = null
        }
    }

    fun togglePinned(
        itemId: String,
        pinned: Boolean,
    ) {
        scope.launchHandled(errorHandler, "toggleDocumentPinned", "Could not update the pin.", itemId) {
            itemActions.setLibraryItemPinned(itemId, pinned)
        }
    }

    fun recordOpened(itemId: String) {
        scope.launchHandled(errorHandler, "recordDocumentOpened", "", itemId) {
            itemActions.recordLibraryItemOpened(itemId)
        }
    }

    fun moveItems(
        ids: List<String>,
        targetFolderId: String?,
        clearWhenDone: Boolean = false,
    ) {
        if (ids.isEmpty()) return
        scope.launchHandled(errorHandler, "moveSelectedDocuments", "Could not move the documents.", ids.joinToString()) {
            itemActions.moveLibraryItemsToFolder(ids, LibrarySegment.DOCUMENTS, targetFolderId)
            if (clearWhenDone) selection.clear()
        }
    }

    fun deleteSelected() {
        deleteItems(selection.selectedIds.toList(), clearWhenDone = true)
    }

    fun deleteItems(
        ids: List<String>,
        clearWhenDone: Boolean = false,
    ) {
        if (ids.isEmpty()) return
        scope.launchHandled(errorHandler, "deleteSelectedDocuments", "Could not delete the documents.", ids.joinToString()) {
            itemActions.deleteLibraryItems(ids)
            if (clearWhenDone) selection.clear()
        }
    }

    fun shareSelected() {
        shareItems(selectedItemsProvider(), clearWhenDone = true)
    }

    fun shareItems(
        items: List<LibraryDocumentUi>,
        clearWhenDone: Boolean = false,
    ) {
        if (items.isEmpty()) return
        scope.launchHandled(errorHandler, "shareSelectedDocuments", "Could not share the documents.", items.map { it.id }.joinToString()) {
            val shared =
                itemActions.shareLibraryDocuments(
                    items.map { item ->
                        ShareLibraryDocumentInput(
                            itemId = item.id,
                            fileName = item.title,
                            mimeType = item.mimeType,
                        )
                    },
                )
            if (shared < items.size) {
                errorHandler.handleStudioFailure(
                    operationName = "shareSelectedDocumentsPartial",
                    userMessage = "Some documents could not be shared.",
                    cause = IllegalStateException("Unreadable library items skipped"),
                    devMessage = "share skipped ${items.size - shared} of ${items.size} items",
                )
            }
            if (clearWhenDone) selection.clear()
        }
    }
}
