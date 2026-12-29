package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.library.GetLibraryItemByIdUseCase
import com.browntowndev.enclave.application.usecase.library.GetLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.application.usecase.library.ReadLibraryItemBytesUseCase
import com.browntowndev.enclave.application.usecase.library.RenderLibraryItemPdfPageUseCase
import com.browntowndev.enclave.application.usecase.library.SaveLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.application.usecase.library.SetLibraryItemPinnedToHistoryUseCase
import com.browntowndev.enclave.application.usecase.studio.ShareStudioMediaUseCase
import com.browntowndev.enclave.core.testing.FakeLibraryBlobUploadSyncPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemStatePort
import com.browntowndev.enclave.core.testing.FakeLibraryPdfRenderPort
import com.browntowndev.enclave.core.testing.FakeShareMediaPort
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryDocumentViewerViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val itemPort = FakeLibraryItemPort()
    private val uploadPort = FakeLibraryBlobUploadSyncPort()
    private val statePort = FakeLibraryItemStatePort()
    private val pdfRenderPort = FakeLibraryPdfRenderPort()
    private val sharePort = FakeShareMediaPort()

    private lateinit var viewModel: LibraryDocumentViewerViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        viewModel =
            LibraryDocumentViewerViewModel(
                itemDeps =
                    LibraryDocumentViewerItemDeps(
                        getLibraryItemById = GetLibraryItemByIdUseCase(itemPort),
                        readLibraryItemBytes = ReadLibraryItemBytesUseCase(itemPort, uploadPort),
                        renderPdfPage = RenderLibraryItemPdfPageUseCase(pdfRenderPort),
                        shareStudioMedia = ShareStudioMediaUseCase(sharePort),
                    ),
                stateDeps =
                    LibraryDocumentViewerStateDeps(
                        getInteractiveState = GetLibraryItemInteractiveStateUseCase(statePort),
                        saveInteractiveState = SaveLibraryItemInteractiveStateUseCase(statePort),
                        setPinnedToHistory = SetLibraryItemPinnedToHistoryUseCase(itemPort),
                    ),
            )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `load HTML item exposes its text and persisted state`() =
        runTest(testDispatcher.scheduler) {
            val html = "<html><body>Living doc</body></html>"
            uploadPort.localFiles["file:///living.html"] = html.toByteArray()
            itemPort.seed(sampleItem(id = "html-1", mimeType = "text/html", localUri = "file:///living.html"))
            statePort.saveState(LibraryItemState(itemId = "html-1", stateJson = "{\"count\":2}", updatedAtMillis = 10L))
            statePort.saveRequests.clear()

            viewModel.load("html-1")
            runCurrent()

            val state = requireNotNull(viewModel.uiState.value)
            assertEquals(LibraryDocumentViewerKind.HTML, state.kind)
            assertEquals("Playbook", state.title)
            assertEquals(html, (state.content as? LibraryDocumentContent.Html)?.htmlText)
            assertEquals("{\"count\":2}", (state.content as? LibraryDocumentContent.Html)?.initialStateJson)
        }

    @Test
    fun `bridge state writes debounce to one save with the latest JSON`() =
        runTest(testDispatcher.scheduler) {
            uploadPort.localFiles["file:///living.html"] = "<html></html>".toByteArray()
            itemPort.seed(sampleItem(id = "html-1", mimeType = "text/html", localUri = "file:///living.html"))
            viewModel.load("html-1")
            runCurrent()

            viewModel.onInteractiveStateChanged("{\"step\":1}")
            advanceTimeBy(300)
            viewModel.onInteractiveStateChanged("{\"step\":2}")
            advanceTimeBy(300)
            viewModel.onInteractiveStateChanged("{\"step\":3}")
            assertTrue(statePort.saveRequests.isEmpty())

            advanceTimeBy(500)
            runCurrent()

            assertEquals(1, statePort.saveRequests.size)
            assertEquals("{\"step\":3}", statePort.saveRequests.single().stateJson)
        }

    @Test
    fun `save failure surfaces a snackbar message that can be consumed`() =
        runTest(testDispatcher.scheduler) {
            uploadPort.localFiles["file:///living.html"] = "<html></html>".toByteArray()
            itemPort.seed(sampleItem(id = "html-1", mimeType = "text/html", localUri = "file:///living.html"))
            viewModel.load("html-1")
            runCurrent()
            statePort.failure = IllegalStateException("locked")

            viewModel.onInteractiveStateChanged("{\"step\":1}")
            advanceTimeBy(500)
            runCurrent()

            assertEquals("Could not save document state", requireNotNull(viewModel.uiState.value).snackbarMessage)
            viewModel.consumeSnackbar()
            assertNull(requireNotNull(viewModel.uiState.value).snackbarMessage)
        }

    @Test
    fun `load PDF item renders first page and pages on demand without duplicates`() =
        runTest(testDispatcher.scheduler) {
            pdfRenderPort.pageCount = 3
            pdfRenderPort.pngBytes = byteArrayOf(9, 8, 7)
            itemPort.seed(sampleItem(id = "pdf-1", mimeType = "application/pdf", localUri = "file:///doc.pdf"))
            viewModel.load("pdf-1")
            runCurrent()

            val loaded = requireNotNull(viewModel.uiState.value)
            assertEquals(LibraryDocumentViewerKind.PDF, loaded.kind)
            assertEquals(3, (loaded.content as? LibraryDocumentContent.Pdf)?.pageCount)
            assertTrue(requireNotNull((loaded.content as? LibraryDocumentContent.Pdf)?.pdfPages?.get(0)).contentEquals(byteArrayOf(9, 8, 7)))

            viewModel.onPdfPageRequested(2)
            viewModel.onPdfPageRequested(2)
            runCurrent()

            assertEquals(1, pdfRenderPort.requests.count { it == ("pdf-1" to 2) })
            assertTrue(requireNotNull((requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Pdf)?.pdfPages?.get(2)).contentEquals(byteArrayOf(9, 8, 7)))
        }

    @Test
    fun `toggle pin updates History pin on the item`() =
        runTest(testDispatcher.scheduler) {
            itemPort.seed(sampleItem(id = "doc-1", mimeType = "application/pdf", localUri = "file:///doc.pdf"))
            viewModel.load("doc-1")
            runCurrent()

            viewModel.togglePinnedToHistory()
            runCurrent()

            assertTrue(requireNotNull(viewModel.uiState.value).pinnedToHistory)
            assertTrue(requireNotNull(itemPort.getItemById("doc-1")).pinnedToHistory)
        }

    @Test
    fun `Office item loads as fallback kind`() =
        runTest(testDispatcher.scheduler) {
            itemPort.seed(
                sampleItem(
                    id = "docx-1",
                    mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    localUri = "file:///spec.docx",
                ),
            )

            viewModel.load("docx-1")
            runCurrent()

            val state = requireNotNull(viewModel.uiState.value)
            assertEquals(LibraryDocumentViewerKind.FALLBACK, state.kind)
            assertEquals("Playbook", state.title)
        }
}

private fun sampleItem(
    id: String,
    mimeType: String,
    localUri: String,
): LibraryItem =
    LibraryItem(
        id = id,
        title = "Playbook",
        mimeType = mimeType,
        segment = LibrarySegment.DOCUMENTS,
        createdAt = 100L,
        modifiedAt = 200L,
        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "session-1"),
        localUri = localUri,
        isInteractiveHtml = mimeType == "text/html",
    )
