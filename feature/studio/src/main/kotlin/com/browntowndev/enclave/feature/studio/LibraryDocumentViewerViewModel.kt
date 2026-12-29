package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.library.GetLibraryItemByIdUseCase
import com.browntowndev.enclave.application.usecase.library.GetLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.application.usecase.library.ReadLibraryItemBytesUseCase
import com.browntowndev.enclave.application.usecase.library.RenderLibraryItemPdfPageUseCase
import com.browntowndev.enclave.application.usecase.library.SaveLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.application.usecase.library.SetLibraryItemPinnedToHistoryUseCase
import com.browntowndev.enclave.application.usecase.studio.ShareStudioMediaUseCase
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Viewer presentation kind for one Library document (ENC-1088). */
@Immutable
enum class LibraryDocumentViewerKind {
    LOADING,
    HTML,
    PDF,
    FALLBACK,
}

/**
 * Fullscreen document viewer state (ENC-1088); one instance per opened item.
 * Plain classes, not data classes, because [LibraryDocumentContent.Pdf.pdfPages] holds
 * rendered page bytes that must stay out of the data-class state rules (ENC-901).
 */
@Immutable
class LibraryDocumentViewerUiState(
    val itemId: String,
    val kind: LibraryDocumentViewerKind,
    val title: String,
    val content: LibraryDocumentContent? = null,
    val pinnedToHistory: Boolean = false,
    val snackbarMessage: String? = null,
) {
    fun copy(
        kind: LibraryDocumentViewerKind = this.kind,
        title: String = this.title,
        content: LibraryDocumentContent? = this.content,
        pinnedToHistory: Boolean = this.pinnedToHistory,
        snackbarMessage: String? = this.snackbarMessage,
    ): LibraryDocumentViewerUiState =
        LibraryDocumentViewerUiState(
            itemId = itemId,
            kind = kind,
            title = title,
            content = content,
            pinnedToHistory = pinnedToHistory,
            snackbarMessage = snackbarMessage,
        )
}

/** Loaded viewer payload for the state's [LibraryDocumentViewerKind] (ENC-1088). */
@Immutable
sealed class LibraryDocumentContent {
    /** Living-HTML text plus its persisted interactive state. */
    class Html(
        val htmlText: String?,
        val initialStateJson: String,
    ) : LibraryDocumentContent()

    /** Paged-PDF render state: total pages plus rendered page bytes. */
    class Pdf(
        val pageCount: Int,
        val pdfPages: Map<Int, ByteArray> = emptyMap(),
    ) : LibraryDocumentContent() {
        fun copy(
            pageCount: Int = this.pageCount,
            pdfPages: Map<Int, ByteArray> = this.pdfPages,
        ): Pdf = Pdf(pageCount = pageCount, pdfPages = pdfPages)
    }
}

/**
 * Owns the fullscreen document viewer (ENC-1088): loads the item, its HTML
 * text or PDF pages, and its persisted interactive state; debounces bridge
 * saves (500 ms, last write wins) and surfaces save failures as a snackbar.
 */
@HiltViewModel
class LibraryDocumentViewerViewModel
    @Inject
    constructor(
        private val itemDeps: LibraryDocumentViewerItemDeps,
        private val stateDeps: LibraryDocumentViewerStateDeps,
    ) : ViewModel() {
        private val getLibraryItemById: GetLibraryItemByIdUseCase get() = itemDeps.getLibraryItemById
        private val readLibraryItemBytes: ReadLibraryItemBytesUseCase get() = itemDeps.readLibraryItemBytes
        private val renderPdfPage: RenderLibraryItemPdfPageUseCase get() = itemDeps.renderPdfPage
        private val shareStudioMedia: ShareStudioMediaUseCase get() = itemDeps.shareStudioMedia
        private val getInteractiveState: GetLibraryItemInteractiveStateUseCase get() = stateDeps.getInteractiveState
        private val saveInteractiveState: SaveLibraryItemInteractiveStateUseCase get() = stateDeps.saveInteractiveState
        private val setPinnedToHistory: SetLibraryItemPinnedToHistoryUseCase get() = stateDeps.setPinnedToHistory
        private val _uiState = MutableStateFlow<LibraryDocumentViewerUiState?>(null)
        val uiState: StateFlow<LibraryDocumentViewerUiState?> = _uiState.asStateFlow()

        private var loadedItemId: String? = null
        private var currentItem: LibraryItem? = null
        private var saveJob: Job? = null
        private val pdfPageRequestsInFlight = mutableSetOf<Int>()

        fun load(itemId: String) {
            if (loadedItemId == itemId) return
            loadedItemId = itemId
            pdfPageRequestsInFlight.clear()
            _uiState.value =
                LibraryDocumentViewerUiState(
                    itemId = itemId,
                    kind = LibraryDocumentViewerKind.LOADING,
                    title = "",
                )
            viewModelScope.launch {
                try {
                    loadItem(itemId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _uiState.update { current ->
                        current?.copy(
                            kind = LibraryDocumentViewerKind.FALLBACK,
                            snackbarMessage = "Could not open this document",
                        )
                    }
                }
            }
        }

        private suspend fun loadItem(itemId: String) {
            val item = getLibraryItemById(itemId)
            currentItem = item
            if (item == null) {
                _uiState.value =
                    LibraryDocumentViewerUiState(
                        itemId = itemId,
                        kind = LibraryDocumentViewerKind.FALLBACK,
                        title = "",
                    )
                return
            }
            when (viewerKindFor(item)) {
                LibraryDocumentViewerKind.HTML -> loadHtml(item)
                LibraryDocumentViewerKind.PDF -> loadPdf(item)
                else -> {
                    _uiState.value =
                        LibraryDocumentViewerUiState(
                            itemId = item.id,
                            kind = LibraryDocumentViewerKind.FALLBACK,
                            title = item.title,
                            pinnedToHistory = item.pinnedToHistory,
                        )
                }
            }
        }

        private suspend fun loadHtml(item: LibraryItem) {
            val bytes = readLibraryItemBytes(item.id)
            val savedState = getInteractiveState(item.id)
            _uiState.value =
                LibraryDocumentViewerUiState(
                    itemId = item.id,
                    kind = LibraryDocumentViewerKind.HTML,
                    title = item.title,
                    content =
                        LibraryDocumentContent.Html(
                            htmlText = bytes?.toString(Charsets.UTF_8),
                            initialStateJson = savedState?.stateJson ?: "{}",
                        ),
                    pinnedToHistory = item.pinnedToHistory,
                )
        }

        private suspend fun loadPdf(item: LibraryItem) {
            val firstPage = renderPdfPage(item.id, pageIndex = 0)
            _uiState.value =
                LibraryDocumentViewerUiState(
                    itemId = item.id,
                    kind = LibraryDocumentViewerKind.PDF,
                    title = item.title,
                    content =
                        LibraryDocumentContent.Pdf(
                            pageCount = firstPage?.pageCount ?: 0,
                            pdfPages = firstPage?.let { mapOf(0 to it.pngBytes) } ?: emptyMap(),
                        ),
                    pinnedToHistory = item.pinnedToHistory,
                )
        }

        /** Bridge write entry point: debounced, last write wins (ENC-1088). */
        fun onInteractiveStateChanged(stateJson: String) {
            val itemId = loadedItemId ?: return
            saveJob?.cancel()
            saveJob =
                viewModelScope.launch {
                    delay(SAVE_DEBOUNCE_MILLIS)
                    try {
                        // False means a newer record already won; nothing to surface.
                        saveInteractiveState(
                            LibraryItemState(
                                itemId = itemId,
                                stateJson = stateJson,
                                updatedAtMillis = System.currentTimeMillis(),
                            ),
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        _uiState.update { current ->
                            current?.copy(snackbarMessage = "Could not save document state")
                        }
                    }
                }
        }

        fun onPdfPageRequested(pageIndex: Int) {
            val state = _uiState.value ?: return
            val pdf = state.content as? LibraryDocumentContent.Pdf ?: return
            if (state.kind != LibraryDocumentViewerKind.PDF) return
            if (pageIndex in pdf.pdfPages || pageIndex in pdfPageRequestsInFlight) return
            if (pageIndex !in 0 until pdf.pageCount) return
            pdfPageRequestsInFlight += pageIndex
            viewModelScope.launch {
                try {
                    val rendered = renderPdfPage(state.itemId, pageIndex)
                    if (rendered != null) {
                        _uiState.update { current ->
                            val currentPdf = current?.content as? LibraryDocumentContent.Pdf
                            current?.copy(
                                content =
                                    currentPdf?.copy(
                                        pageCount = rendered.pageCount,
                                        pdfPages = currentPdf.pdfPages + (pageIndex to rendered.pngBytes),
                                    ),
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The page keeps its skeleton; the next scroll retries.
                } finally {
                    pdfPageRequestsInFlight -= pageIndex
                }
            }
        }

        fun togglePinnedToHistory() {
            val state = _uiState.value ?: return
            val target = !state.pinnedToHistory
            viewModelScope.launch {
                try {
                    setPinnedToHistory(state.itemId, target)
                    currentItem = currentItem?.copy(pinnedToHistory = target)
                    _uiState.update { current -> current?.copy(pinnedToHistory = target) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _uiState.update { current ->
                        current?.copy(snackbarMessage = "Could not update History pin")
                    }
                }
            }
        }

        fun shareDocument() {
            val item = currentItem ?: return
            if (item.localUri.isBlank()) return
            shareStudioMedia(listOf(item.localUri), item.mimeType)
        }

        fun consumeSnackbar() {
            _uiState.update { current -> current?.copy(snackbarMessage = null) }
        }

        private companion object {
            const val SAVE_DEBOUNCE_MILLIS: Long = 500L
        }
    }

internal fun viewerKindFor(item: LibraryItem): LibraryDocumentViewerKind {
    val mimeType = item.mimeType.lowercase()
    return when {
        mimeType == "text/html" || mimeType == "application/xhtml+xml" -> LibraryDocumentViewerKind.HTML
        mimeType == "application/pdf" -> LibraryDocumentViewerKind.PDF
        else -> LibraryDocumentViewerKind.FALLBACK
    }
}
