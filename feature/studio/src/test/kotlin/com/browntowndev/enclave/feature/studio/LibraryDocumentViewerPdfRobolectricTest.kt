package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * PDF-success viewer tests (ENC-1314) running under Robolectric so
 * BitmapFactory decodes the committed fixture-page.png.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
class LibraryDocumentViewerPdfRobolectricTest {
    private val testDispatcher = StandardTestDispatcher()
    private val harness = LibraryDocumentViewerTestHarness()
    private lateinit var viewModel: LibraryDocumentViewerViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        harness.pdfRenderPort.pngBytes =
            requireNotNull(javaClass.getResourceAsStream("/library/fixture-page.png")).readBytes()
        viewModel = harness.createViewModel()
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `load PDF item renders first page and pages on demand without duplicates`() =
        runTest(testDispatcher.scheduler) {
            harness.pdfRenderPort.pageCount = 3
            harness.uploadPort.localFiles["file:///doc.pdf"] = byteArrayOf(37, 80, 68, 70)
            harness.itemPort.seed(sampleItem(id = "pdf-1", mimeType = "application/pdf", localUri = "file:///doc.pdf"))
            viewModel.load("pdf-1")
            awaitState { viewModel.uiState.value?.content is LibraryDocumentContent.Pdf }

            val loaded = requireNotNull(viewModel.uiState.value)
            assertTrue(loaded.content is LibraryDocumentContent.Pdf)
            assertEquals(3, (loaded.content as? LibraryDocumentContent.Pdf)?.pageCount)
            assertEquals(OperationOutcomeKind.SUCCESS, harness.telemetry.emittedOperationOutcomes.single().outcome)

            viewModel.onPdfPageRequested(2)
            viewModel.onPdfPageRequested(2)
            runCurrent()
            awaitState { harness.pdfRenderPort.requests.count { it.pageIndex == 2 } == 1 }

            assertEquals(1, harness.pdfRenderPort.requests.count { it.pageIndex == 2 })
            assertTrue(
                harness.pdfRenderPort.requests
                    .filter { it.pageIndex == 0 }
                    .single()
                    .pdfBytes
                    .contentEquals(byteArrayOf(37, 80, 68, 70)),
            )
        }

    @Test
    fun `toggle pin updates History pin on the item`() =
        runTest(testDispatcher.scheduler) {
            harness.uploadPort.localFiles["file:///doc.pdf"] = byteArrayOf(37, 80, 68, 70)
            harness.itemPort.seed(sampleItem(id = "doc-1", mimeType = "application/pdf", localUri = "file:///doc.pdf"))
            viewModel.load("doc-1")
            awaitState { viewModel.uiState.value?.content is LibraryDocumentContent.Pdf }

            viewModel.togglePinnedToHistory()
            runCurrent()

            assertTrue(requireNotNull(viewModel.uiState.value).pinnedToHistory)
            assertTrue(requireNotNull(harness.itemPort.getItemById("doc-1")).pinnedToHistory)
        }
}
