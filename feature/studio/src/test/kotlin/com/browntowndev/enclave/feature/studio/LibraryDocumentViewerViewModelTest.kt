package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.port.repository.OfficeDocumentRenderResult
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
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
    private val harness = LibraryDocumentViewerTestHarness()
    private lateinit var viewModel: LibraryDocumentViewerViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        viewModel = harness.createViewModel()
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `load HTML item exposes its text and persisted state`() =
        runTest(testDispatcher.scheduler) {
            val html = "<html><body>Living doc</body></html>"
            harness.uploadPort.localFiles["file:///living.html"] = html.toByteArray()
            harness.itemPort.seed(sampleItem(id = "html-1", mimeType = "text/html", localUri = "file:///living.html"))
            harness.statePort.saveState(LibraryItemState(itemId = "html-1", stateJson = "{\"count\":2}", updatedAtMillis = 10L))
            harness.statePort.saveRequests.clear()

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
            seedAndLoadHtml()

            viewModel.onInteractiveStateChanged("{\"step\":1}")
            advanceTimeBy(300)
            viewModel.onInteractiveStateChanged("{\"step\":2}")
            advanceTimeBy(300)
            viewModel.onInteractiveStateChanged("{\"step\":3}")
            assertTrue(harness.statePort.saveRequests.isEmpty())

            advanceTimeBy(500)
            runCurrent()

            assertEquals(1, harness.statePort.saveRequests.size)
            assertEquals("{\"step\":3}", harness.statePort.saveRequests.single().stateJson)
        }

    @Test
    fun `save failure surfaces a snackbar message that can be consumed`() =
        runTest(testDispatcher.scheduler) {
            seedAndLoadHtml()
            harness.statePort.failure = IllegalStateException("locked")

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
            seedAndLoadHtml("<html>v1</html>")
            assertEquals("<html>v1</html>", (requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Html)?.htmlText)

            harness.uploadPort.localFiles["file:///living.html"] = "<html>v2</html>".toByteArray()
            viewModel.load("html-1")
            runCurrent()

            assertEquals("<html>v2</html>", (requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Html)?.htmlText)
        }

    @Test
    fun `invalid bridge payload is rejected with a snackbar and no save`() =
        runTest(testDispatcher.scheduler) {
            seedAndLoadHtml()

            viewModel.onInteractiveStateChanged("not-json")
            advanceTimeBy(600)
            runCurrent()

            assertTrue(harness.statePort.saveRequests.isEmpty())
            assertEquals("Could not save document state", requireNotNull(viewModel.uiState.value).snackbarMessage)
        }

    private suspend fun kotlinx.coroutines.test.TestScope.seedAndLoadHtml(html: String = "<html></html>") {
        harness.uploadPort.localFiles["file:///living.html"] = html.toByteArray()
        harness.itemPort.seed(sampleItem(id = "html-1", mimeType = "text/html", localUri = "file:///living.html"))
        viewModel.load("html-1")
        runCurrent()
    }

    @Test
    fun `unsupported binary item shows a named error`() =
        runTest(testDispatcher.scheduler) {
            harness.itemPort.seed(sampleItem(id = "bin-1", mimeType = "application/octet-stream", localUri = "file:///blob.bin"))

            viewModel.load("bin-1")
            runCurrent()

            val state = requireNotNull(viewModel.uiState.value)
            val error = state.content as? LibraryDocumentContent.Error
            assertEquals("This document type cannot be opened here.", error?.message)
            assertEquals("Playbook", state.title)
            val outcome = harness.telemetry.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
        }

    @Test
    fun `docx item renders to Office HTML content and records success outcome`() =
        runTest(testDispatcher.scheduler) {
            val renderedHtml = "<!DOCTYPE html><html><head></head><body><h1>Report</h1></body></html>"
            harness.officeRenderPort.result = OfficeDocumentRenderResult.Rendered(renderedHtml)
            harness.uploadPort.localFiles["file:///report.docx"] = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
            harness.itemPort.seed(sampleItem(id = "docx-1", mimeType = MimeType.WORD.value, localUri = "file:///report.docx"))

            viewModel.load("docx-1")
            runCurrent()

            val state = requireNotNull(viewModel.uiState.value)
            val office = state.content as? LibraryDocumentContent.Office
            assertEquals(renderedHtml, office?.htmlText)
            assertEquals(OperationOutcomeKind.SUCCESS, harness.telemetry.emittedOperationOutcomes.single().outcome)
        }

    @Test
    fun `office render errors map to distinct user-facing messages and error types`() =
        runTest(testDispatcher.scheduler) {
            harness.uploadPort.localFiles["file:///doc.docx"] = byteArrayOf(1, 2, 3)
            harness.itemPort.seed(sampleItem(id = "legacy-1", mimeType = "application/msword", localUri = "file:///doc.docx"))
            harness.officeRenderPort.result = OfficeDocumentRenderResult.UnsupportedLegacyFormat
            viewModel.load("legacy-1")
            runCurrent()
            assertEquals(
                "Legacy Office formats (.doc, .xls, .ppt) are not supported. Save the file as .docx, .xlsx, or .pptx to view it.",
                (requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Error)?.message,
            )

            harness.officeRenderPort.result = OfficeDocumentRenderResult.PasswordProtected
            viewModel.load("legacy-1")
            runCurrent()
            assertEquals(
                "Password-protected Office files cannot be opened here.",
                (requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Error)?.message,
            )

            harness.officeRenderPort.result = OfficeDocumentRenderResult.InvalidOrCorrupt
            viewModel.load("legacy-1")
            runCurrent()
            assertEquals(
                "This Office document could not be opened. Its file may be missing or damaged.",
                (requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Error)?.message,
            )

            harness.itemPort.seed(sampleItem(id = "docx-missing", mimeType = MimeType.WORD.value, localUri = "file:///missing.docx"))
            viewModel.load("docx-missing")
            runCurrent()
            assertEquals(
                "This document could not be loaded. Its file may be missing or damaged.",
                (requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Error)?.message,
            )
            assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, harness.telemetry.emittedOperationOutcomes.last().errorType)
        }

    @Test
    fun `unloadable PDF shows a named error and records a failure outcome`() =
        runTest(testDispatcher.scheduler) {
            harness.pdfRenderPort.returnsNull = true
            harness.uploadPort.localFiles["file:///broken.pdf"] = byteArrayOf(1, 2, 3)
            harness.itemPort.seed(sampleItem(id = "broken-1", mimeType = "application/pdf", localUri = "file:///broken.pdf"))

            viewModel.load("broken-1")
            awaitState { viewModel.uiState.value?.content is LibraryDocumentContent.Error }

            val error = requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Error
            assertEquals("This PDF could not be opened. Its file may be missing or damaged.", error?.message)
            val outcome = harness.telemetry.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals("library.document.open", outcome.operationName.value)
        }

    @Test
    fun `PDF page that cannot be decoded shows a named error and records a failure outcome`() =
        runTest(testDispatcher.scheduler) {
            harness.pdfRenderPort.pageCount = 1
            harness.pdfRenderPort.pngBytes = byteArrayOf(9, 8, 7)
            harness.uploadPort.localFiles["file:///garbled.pdf"] = byteArrayOf(1, 2, 3)
            harness.itemPort.seed(sampleItem(id = "garbled-1", mimeType = "application/pdf", localUri = "file:///garbled.pdf"))

            viewModel.load("garbled-1")
            awaitState { viewModel.uiState.value?.content is LibraryDocumentContent.Error }

            val content = requireNotNull(viewModel.uiState.value).content
            val error = content as? LibraryDocumentContent.Error
            assertEquals("This PDF could not be opened. Its file may be missing or damaged.", error?.message)
            val outcome = harness.telemetry.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
        }

    @Test
    fun `HTML item with missing bytes shows a named error`() =
        runTest(testDispatcher.scheduler) {
            harness.itemPort.seed(sampleItem(id = "html-gone", mimeType = "text/html", localUri = "file:///gone.html"))

            viewModel.load("html-gone")
            runCurrent()

            val error = requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Error
            assertEquals("This document could not be loaded. Its file may be missing or damaged.", error?.message)
            assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, harness.telemetry.emittedOperationOutcomes.single().errorType)
        }
}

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
