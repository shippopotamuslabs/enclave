package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.library.SaveLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Debounced bridge-save owner for the document viewer (ENC-1088).
 * Extracted from [LibraryDocumentViewerViewModel] so the ViewModel stays
 * under the function-count threshold; validation and UI updates stay there.
 * [flush] persists a still-debounced write immediately when the viewer
 * switches items, so switching never drops the previous item's last edit.
 */
internal class LibraryDocumentViewerSaver(
    private val scope: CoroutineScope,
    private val saveInteractiveState: SaveLibraryItemInteractiveStateUseCase,
) {
    private var saveJob: Job? = null
    private var pendingJson: String? = null
    private var pendingItemId: String? = null

    fun schedule(
        itemId: String,
        stateJson: String,
        isCurrent: () -> Boolean,
        onSaved: () -> Unit,
        onError: () -> Unit,
    ) {
        pendingItemId = itemId
        pendingJson = stateJson
        saveJob?.cancel()
        saveJob =
            scope.launch {
                delay(SAVE_DEBOUNCE_MILLIS)
                savePending(isCurrent, onSaved, onError)
            }
    }

    fun flush() {
        val json = pendingJson ?: return
        val itemId = pendingItemId ?: return
        saveJob?.cancel()
        saveJob = null
        pendingJson = null
        pendingItemId = null
        scope.launch {
            try {
                persist(itemId, json)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Flushed saves stay silent; the new item owns the UI now.
            }
        }
    }

    private suspend fun savePending(
        isCurrent: () -> Boolean,
        onSaved: () -> Unit,
        onError: () -> Unit,
    ) {
        val json = pendingJson ?: return
        val itemId = pendingItemId ?: return
        pendingJson = null
        pendingItemId = null
        try {
            persist(itemId, json)
            if (isCurrent()) onSaved()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (isCurrent()) onError()
        }
    }

    private suspend fun persist(
        itemId: String,
        stateJson: String,
    ) {
        // False means a strictly newer record already won; nothing to surface.
        saveInteractiveState(
            LibraryItemState(
                itemId = itemId,
                stateJson = stateJson,
                updatedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    private companion object {
        const val SAVE_DEBOUNCE_MILLIS: Long = 500L
    }
}
