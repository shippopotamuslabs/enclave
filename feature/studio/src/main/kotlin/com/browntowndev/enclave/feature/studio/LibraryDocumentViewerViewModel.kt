package com.browntowndev.enclave.feature.studio

import android.graphics.BitmapFactory
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.repository.OfficeDocumentRenderResult
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.emitFailureOutcomeSafely
import com.browntowndev.enclave.application.telemetry.emitSuccessOutcomeSafely
import com.browntowndev.enclave.application.usecase.library.GetLibraryItemByIdUseCase
import com.browntowndev.enclave.application.usecase.library.GetLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.application.usecase.library.ReadLibraryItemBytesUseCase
import com.browntowndev.enclave.application.usecase.library.RenderLibraryItemPdfPageUseCase
import com.browntowndev.enclave.application.usecase.library.RenderLibraryOfficeDocumentUseCase
import com.browntowndev.enclave.application.usecase.library.SaveLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.application.usecase.library.SetLibraryItemPinnedToHistoryUseCase
import com.browntowndev.enclave.application.usecase.studio.ShareStudioMediaUseCase
import com.browntowndev.enclave.domain.model.library.LibraryDocumentFormat
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject

/**
 * Fullscreen document viewer state (ENC-1088); one instance per opened item.
 * Plain classes, not data classes, because [LibraryDocumentContent.Pdf.pdfPages] holds
 * rendered page bytes that must stay out of the data-class state rules (ENC-901).
 */
@Immutable
class LibraryDocumentViewerUiState(
    val itemId: String,
    val title: String,
    val content: LibraryDocumentContent = LibraryDocumentContent.Loading,
    val pinnedToHistory: Boolean = false,
    val snackbarMessage: String? = null,
) {
    fun copy(
        title: String = this.title,
        content: LibraryDocumentContent = this.content,
        pinnedToHistory: Boolean = this.pinnedToHistory,
        snackbarMessage: String? = this.snackbarMessage,
    ): LibraryDocumentViewerUiState =
        LibraryDocumentViewerUiState(
            itemId = itemId,
            title = title,
            content = content,
            pinnedToHistory = pinnedToHistory,
            snackbarMessage = snackbarMessage,
        )
}

/** Viewer payload (ENC-1088): exactly one variant describes the screen body. */
@Immutable
sealed class LibraryDocumentContent {
    /** Item load in flight; body shows the skeleton. */
    data object Loading : LibraryDocumentContent()

    /** Document could not be loaded or rendered; body names the problem (ENC-1314). */
    class Error(
        val message: String,
    ) : LibraryDocumentContent()

    /** Living-HTML text plus its persisted interactive state. */
    class Html(
        val htmlText: String,
        val initialStateJson: String,
    ) : LibraryDocumentContent()

    /** Converted Office document HTML rendered in a script-free WebView (ENC-1486). */
    class Office(
        val htmlText: String,
    ) : LibraryDocumentContent()

    /** Paged-PDF render state: total pages plus decoded page bitmaps. */
    class Pdf(
        val pageCount: Int,
        val pdfPages: Map<Int, ImageBitmap> = emptyMap(),
    ) : LibraryDocumentContent() {
        fun copy(
            pageCount: Int = this.pageCount,
            pdfPages: Map<Int, ImageBitmap> = this.pdfPages,
        ): Pdf = Pdf(pageCount = pageCount, pdfPages = pdfPages)
    }
}

/**
 * Owns the fullscreen document viewer (ENC-1088): loads the item, its HTML
 * text or PDF pages, and its persisted interactive state; debounces bridge
 * saves (500 ms, last write wins) and surfaces save failures as a snackbar.
 * Every load bumps a generation counter so completions for a previous item
 * can never overwrite the current one; reopening an item always reloads.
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
        private val renderOfficeDocument: RenderLibraryOfficeDocumentUseCase get() = itemDeps.renderOfficeDocument
        private val shareStudioMedia: ShareStudioMediaUseCase get() = itemDeps.shareStudioMedia
        private val getInteractiveState: GetLibraryItemInteractiveStateUseCase get() = stateDeps.getInteractiveState
        private val setPinnedToHistory: SetLibraryItemPinnedToHistoryUseCase get() = stateDeps.setPinnedToHistory
        private val saver = LibraryDocumentViewerSaver(viewModelScope, stateDeps.saveInteractiveState)
        private val _uiState = MutableStateFlow<LibraryDocumentViewerUiState?>(null)
        val uiState: StateFlow<LibraryDocumentViewerUiState?> = _uiState.asStateFlow()

        private var loadGeneration: Int = 0
        private var loadJob: Job? = null
        private var currentItem: LibraryItem? = null
        private val pdfPageRequestsInFlight = mutableSetOf<Int>()

        fun load(itemId: String) {
            saver.flush()
            val generation = ++loadGeneration
            pdfPageRequestsInFlight.clear()
            loadJob?.cancel()
            _uiState.value =
                LibraryDocumentViewerUiState(
                    itemId = itemId,
                    title = "",
                    content = LibraryDocumentContent.Loading,
                )
            loadJob =
                viewModelScope.launch {
                    try {
                        loadItem(itemId, generation)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        if (generation == loadGeneration) {
                            _uiState.update { current ->
                                current?.copy(
                                    content = LibraryDocumentContent.Error("This document could not be opened."),
                                )
                            }
                            itemDeps.telemetry.recordOpenOutcome(OperationErrorType.UNEXPECTED_FAILURE)
                        }
                    }
                }
        }

        private suspend fun loadItem(
            itemId: String,
            generation: Int,
        ) {
            val item = getLibraryItemById(itemId)
            if (generation != loadGeneration) return
            currentItem = item
            if (item == null) {
                _uiState.value =
                    LibraryDocumentViewerUiState(
                        itemId = itemId,
                        title = "",
                        content = LibraryDocumentContent.Error("This document is no longer in your Library."),
                    )
                itemDeps.telemetry.recordOpenOutcome(OperationErrorType.RESOURCE_NOT_FOUND)
                return
            }
            when (LibraryMimeResolver.documentFormatFor(item.mimeType, item.isInteractiveHtml)) {
                LibraryDocumentFormat.HTML -> loadHtml(item, generation)
                LibraryDocumentFormat.PDF -> loadPdf(item, generation)
                LibraryDocumentFormat.OFFICE -> {
                    val result = renderOfficeDocument(item.id)
                    if (generation != loadGeneration) return
                    val (state, errorType) = officeOpenOutcome(item, result)
                    _uiState.value = state
                    itemDeps.telemetry.recordOpenOutcome(errorType)
                }
                LibraryDocumentFormat.OTHER -> {
                    _uiState.value =
                        LibraryDocumentViewerUiState(
                            itemId = item.id,
                            title = item.title,
                            content =
                                LibraryDocumentContent.Error("This document type cannot be opened here."),
                            pinnedToHistory = item.pinnedToHistory,
                        )
                    itemDeps.telemetry.recordOpenOutcome(OperationErrorType.VALIDATION_FAILED)
                }
            }
        }

        private suspend fun loadHtml(
            item: LibraryItem,
            generation: Int,
        ) {
            val bytes = readLibraryItemBytes(item.id)
            val savedState = getInteractiveState(item.id)
            if (generation != loadGeneration) return
            if (bytes == null) {
                _uiState.value = openErrorState(item, "This document could not be loaded. Its file may be missing or damaged.")
                itemDeps.telemetry.recordOpenOutcome(OperationErrorType.RESOURCE_NOT_FOUND)
                return
            }
            _uiState.value =
                LibraryDocumentViewerUiState(
                    itemId = item.id,
                    title = item.title,
                    content =
                        LibraryDocumentContent.Html(
                            htmlText = bytes.toString(Charsets.UTF_8),
                            initialStateJson = savedState?.stateJson ?: "{}",
                        ),
                    pinnedToHistory = item.pinnedToHistory,
                )
            itemDeps.telemetry.recordOpenOutcome(null)
        }

        private suspend fun loadPdf(
            item: LibraryItem,
            generation: Int,
        ) {
            val firstPage = renderPdfPage(item.id, pageIndex = 0)
            if (generation != loadGeneration) return
            if (firstPage == null || firstPage.pageCount <= 0) {
                _uiState.value = openErrorState(item, "This PDF could not be opened. Its file may be missing or damaged.")
                itemDeps.telemetry.recordOpenOutcome(OperationErrorType.VALIDATION_FAILED)
                return
            }
            val firstBitmap = decodePdfPage(firstPage.pngBytes)
            if (generation != loadGeneration) return
            if (firstBitmap == null) {
                _uiState.value = openErrorState(item, "This PDF could not be opened. Its file may be missing or damaged.")
                itemDeps.telemetry.recordOpenOutcome(OperationErrorType.VALIDATION_FAILED)
                return
            }
            _uiState.value =
                LibraryDocumentViewerUiState(
                    itemId = item.id,
                    title = item.title,
                    content =
                        LibraryDocumentContent.Pdf(
                            pageCount = firstPage.pageCount,
                            pdfPages = mapOf(0 to firstBitmap),
                        ),
                    pinnedToHistory = item.pinnedToHistory,
                )
            itemDeps.telemetry.recordOpenOutcome(null)
        }

        /** Bridge write entry point: validated, then debounced (ENC-1088). */
        fun onInteractiveStateChanged(stateJson: String) {
            val itemId = _uiState.value?.itemId ?: return
            if (!isValidStatePayload(stateJson)) {
                _uiState.update { current ->
                    current?.copy(snackbarMessage = "Could not save document state")
                }
                return
            }
            val generation = loadGeneration
            saver.schedule(
                itemId = itemId,
                stateJson = stateJson,
                isCurrent = { generation == loadGeneration },
                onSaved = {
                    _uiState.update { current ->
                        val html = current?.content as? LibraryDocumentContent.Html
                        if (current == null || html == null) {
                            current
                        } else {
                            current.copy(
                                content =
                                    LibraryDocumentContent.Html(
                                        htmlText = html.htmlText,
                                        initialStateJson = stateJson,
                                    ),
                            )
                        }
                    }
                },
                onError = {
                    _uiState.update { current ->
                        current?.copy(snackbarMessage = "Could not save document state")
                    }
                },
            )
        }

        fun onPdfPageRequested(pageIndex: Int) {
            val state = _uiState.value ?: return
            val pdf = state.content as? LibraryDocumentContent.Pdf ?: return
            if (pageIndex in pdf.pdfPages || pageIndex in pdfPageRequestsInFlight) return
            if (pageIndex !in 0 until pdf.pageCount) return
            val generation = loadGeneration
            val itemId = state.itemId
            pdfPageRequestsInFlight += pageIndex
            viewModelScope.launch {
                try {
                    val rendered = renderPdfPage(itemId, pageIndex)
                    val bitmap = rendered?.let { decodePdfPage(it.pngBytes) }
                    if (rendered != null && bitmap != null && generation == loadGeneration) {
                        applyRenderedPdfPage(pageIndex, bitmap, rendered.pageCount)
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

        private fun applyRenderedPdfPage(
            pageIndex: Int,
            bitmap: ImageBitmap,
            pageCount: Int,
        ) {
            _uiState.update { current ->
                val currentPdf = current?.content as? LibraryDocumentContent.Pdf
                if (current == null || currentPdf == null) {
                    current
                } else {
                    current.copy(
                        content =
                            currentPdf.copy(
                                pageCount = pageCount,
                                pdfPages =
                                    boundedPdfPages(
                                        currentPdf.pdfPages + (pageIndex to bitmap),
                                        pageIndex,
                                    ),
                            ),
                    )
                }
            }
        }

        fun togglePinnedToHistory() {
            val state = _uiState.value ?: return
            val generation = loadGeneration
            val itemId = state.itemId
            val target = !state.pinnedToHistory
            viewModelScope.launch {
                try {
                    setPinnedToHistory(itemId, target)
                    if (generation == loadGeneration) {
                        currentItem = currentItem?.copy(pinnedToHistory = target)
                        _uiState.update { current -> current?.copy(pinnedToHistory = target) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (generation == loadGeneration) {
                        _uiState.update { current ->
                            current?.copy(snackbarMessage = "Could not update History pin")
                        }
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

/** Bridge payloads must be parsable JSON objects under the size cap (ENC-1088). */
internal fun isValidStatePayload(stateJson: String): Boolean {
    if (stateJson.isBlank()) return false
    if (stateJson.toByteArray(Charsets.UTF_8).size > MAX_STATE_JSON_BYTES) return false
    val trimmed = stateJson.trim()
    if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return false
    return try {
        JSONObject(stateJson)
        true
    } catch (_: Exception) {
        false
    }
}

/** Maps an Office render result to viewer state and bounded telemetry error type (ENC-1486). */
private fun officeOpenOutcome(
    item: LibraryItem,
    result: OfficeDocumentRenderResult?,
): Pair<LibraryDocumentViewerUiState, OperationErrorType?> =
    when (result) {
        null ->
            openErrorState(item, "This document could not be loaded. Its file may be missing or damaged.") to
                OperationErrorType.RESOURCE_NOT_FOUND
        is OfficeDocumentRenderResult.Rendered ->
            LibraryDocumentViewerUiState(
                itemId = item.id,
                title = item.title,
                content = LibraryDocumentContent.Office(htmlText = result.html),
                pinnedToHistory = item.pinnedToHistory,
            ) to null
        OfficeDocumentRenderResult.UnsupportedLegacyFormat ->
            openErrorState(
                item,
                "Legacy Office formats (.doc, .xls, .ppt) are not supported. " +
                    "Save the file as .docx, .xlsx, or .pptx to view it.",
            ) to OperationErrorType.VALIDATION_FAILED
        OfficeDocumentRenderResult.PasswordProtected ->
            openErrorState(item, "Password-protected Office files cannot be opened here.") to
                OperationErrorType.VALIDATION_FAILED
        OfficeDocumentRenderResult.InvalidOrCorrupt ->
            openErrorState(item, "This Office document could not be opened. Its file may be missing or damaged.") to
                OperationErrorType.VALIDATION_FAILED
    }

/** Error state for one failed open (ENC-1314). */
private fun openErrorState(
    item: LibraryItem,
    message: String,
): LibraryDocumentViewerUiState =
    LibraryDocumentViewerUiState(
        itemId = item.id,
        title = item.title,
        content = LibraryDocumentContent.Error(message),
        pinnedToHistory = item.pinnedToHistory,
    )

/** Records one bounded open outcome per load through the telemetry facade (ENC-1314). */
private suspend fun Telemetry.recordOpenOutcome(errorType: OperationErrorType?) {
    if (errorType == null) {
        emitSuccessOutcomeSafely(
            operationName = LIBRARY_DOCUMENT_OPEN_OPERATION,
            isTerminal = true,
            timestampMs = System.currentTimeMillis(),
            onFailure = {},
        )
    } else {
        emitFailureOutcomeSafely(
            operationName = LIBRARY_DOCUMENT_OPEN_OPERATION,
            errorType = errorType,
            isTerminal = true,
            timestampMs = System.currentTimeMillis(),
            onFailure = {},
        )
    }
}

private const val LIBRARY_DOCUMENT_OPEN_OPERATION: String = "library.document.open"
private const val MAX_STATE_JSON_BYTES: Int = 512 * 1024

private const val MAX_CACHED_PDF_PAGES: Int = 12

/** Keeps only the rendered pages nearest [centerIndex] so long PDFs stay bounded. */
internal fun boundedPdfPages(
    pages: Map<Int, ImageBitmap>,
    centerIndex: Int,
): Map<Int, ImageBitmap> {
    if (pages.size <= MAX_CACHED_PDF_PAGES) return pages
    return pages.entries
        .sortedBy { kotlin.math.abs(it.key - centerIndex) }
        .take(MAX_CACHED_PDF_PAGES)
        .associate { it.key to it.value }
}

/** Decodes one rendered PNG page off the main thread; null when undecodable. */
internal suspend fun decodePdfPage(pngBytes: ByteArray): ImageBitmap? =
    withContext(Dispatchers.IO) {
        try {
            BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size)?.asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }
