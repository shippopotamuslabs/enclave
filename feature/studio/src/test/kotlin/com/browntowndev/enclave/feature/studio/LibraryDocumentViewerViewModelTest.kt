package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.library.GetLibraryItemByIdUseCase
import com.browntowndev.enclave.application.usecase.library.GetLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.application.usecase.library.ReadLibraryItemBytesUseCase
import com.browntowndev.enclave.application.usecase.library.RenderLibraryItemPdfPageUseCase
import com.browntowndev.enclave.application.usecase.library.SaveLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.application.usecase.library.SetLibraryItemPinnedToHistoryUseCase
import com.browntowndev.enclave.application.usecase.studio.ShareStudioMediaUseCase
import com.browntowndev.enclave.core.testing.FakeDocumentGeneratorPort
import com.browntowndev.enclave.core.testing.FakeLibraryBlobUploadSyncPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemStatePort
import com.browntowndev.enclave.core.testing.FakeLibraryPdfRenderPort
import com.browntowndev.enclave.core.testing.FakeShareMediaPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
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
    private val documentGenerator = FakeDocumentGeneratorPort()
    private val telemetry = FakeTelemetry()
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
                        renderPdfPage = RenderLibraryItemPdfPageUseCase(itemPort, uploadPort, documentGenerator, pdfRenderPort),
                        shareStudioMedia = ShareStudioMediaUseCase(sharePort),
                        telemetry = telemetry,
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
            assertTrue(state.content is LibraryDocumentContent.Html)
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
    fun `reopening the same item reloads regenerated content`() =
        runTest(testDispatcher.scheduler) {
            uploadPort.localFiles["file:///living.html"] = "<html>v1</html>".toByteArray()
            itemPort.seed(sampleItem(id = "html-1", mimeType = "text/html", localUri = "file:///living.html"))
            viewModel.load("html-1")
            runCurrent()
            assertEquals("<html>v1</html>", (requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Html)?.htmlText)

            uploadPort.localFiles["file:///living.html"] = "<html>v2</html>".toByteArray()
            viewModel.load("html-1")
            runCurrent()

            assertEquals("<html>v2</html>", (requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Html)?.htmlText)
        }

    @Test
    fun `invalid bridge payload is rejected with a snackbar and no save`() =
        runTest(testDispatcher.scheduler) {
            uploadPort.localFiles["file:///living.html"] = "<html></html>".toByteArray()
            itemPort.seed(sampleItem(id = "html-1", mimeType = "text/html", localUri = "file:///living.html"))
            viewModel.load("html-1")
            runCurrent()

            viewModel.onInteractiveStateChanged("not-json")
            advanceTimeBy(600)
            runCurrent()

            assertTrue(statePort.saveRequests.isEmpty())
            assertEquals("Could not save document state", requireNotNull(viewModel.uiState.value).snackbarMessage)
        }

    @Test
    fun `foreign Office item without document JSON shows a named error`() =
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
            val error = state.content as? LibraryDocumentContent.Error
            assertEquals("This document type cannot be opened here.", error?.message)
            assertEquals("Playbook", state.title)
            val outcome = telemetry.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
        }

    @Test
    fun `unloadable PDF shows a named error and records a failure outcome`() =
        runTest(testDispatcher.scheduler) {
            pdfRenderPort.returnsNull = true
            uploadPort.localFiles["file:///broken.pdf"] = byteArrayOf(1, 2, 3)
            itemPort.seed(sampleItem(id = "broken-1", mimeType = "application/pdf", localUri = "file:///broken.pdf"))

            viewModel.load("broken-1")
            awaitState { viewModel.uiState.value?.content is LibraryDocumentContent.Error }

            val error = requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Error
            assertEquals("This PDF could not be opened. Its file may be missing or damaged.", error?.message)
            val outcome = telemetry.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals("library.document.open", outcome.operationName.value)
        }

    @Test
    fun `PDF page that cannot be decoded shows a named error and records a failure outcome`() =
        runTest(testDispatcher.scheduler) {
            pdfRenderPort.pageCount = 1
            // Garbage page bytes: decodePdfPage returns null for undecodable input.
            pdfRenderPort.pngBytes = byteArrayOf(9, 8, 7)
            uploadPort.localFiles["file:///garbled.pdf"] = byteArrayOf(1, 2, 3)
            itemPort.seed(sampleItem(id = "garbled-1", mimeType = "application/pdf", localUri = "file:///garbled.pdf"))

            viewModel.load("garbled-1")
            awaitState { viewModel.uiState.value?.content is LibraryDocumentContent.Error }

            val content = requireNotNull(viewModel.uiState.value).content
            val error = content as? LibraryDocumentContent.Error
            assertEquals("This PDF could not be opened. Its file may be missing or damaged.", error?.message)
            val outcome = telemetry.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
        }

    @Test
    fun `HTML item with missing bytes shows a named error`() =
        runTest(testDispatcher.scheduler) {
            itemPort.seed(sampleItem(id = "html-gone", mimeType = "text/html", localUri = "file:///gone.html"))

            viewModel.load("html-gone")
            runCurrent()

            val error = requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Error
            assertEquals("This document could not be loaded. Its file may be missing or damaged.", error?.message)
            assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, telemetry.emittedOperationOutcomes.single().errorType)
        }
}

internal fun sampleItem(
    id: String,
    mimeType: String,
    localUri: String,
    documentJson: String? = null,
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
        documentJson = documentJson,
        isInteractiveHtml = mimeType == "text/html",
    )

/** PDF page decode runs on IO; poll the real thread while flushing the test scheduler. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun kotlinx.coroutines.test.TestScope.awaitState(condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + 5_000L
    while (System.currentTimeMillis() < deadline) {
        runCurrent()
        if (condition()) return
        Thread.sleep(5)
    }
    runCurrent()
    check(condition()) { "condition not met within timeout" }
}
