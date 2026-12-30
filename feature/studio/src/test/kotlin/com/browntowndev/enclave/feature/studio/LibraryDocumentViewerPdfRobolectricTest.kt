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
 * PDF-success viewer tests (ENC-1314): the plain-JUnit
 * [LibraryDocumentViewerViewModelTest] cannot decode any page (its
 * BitmapFactory stub returns null), so first-page rendering, on-demand
 * paging, and the docgen/legacy PDF paths run here under Robolectric,
 * where the fake render port returns the decodable fixture-page.png.
 * The undecodable-page error case stays in the plain test class.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
class LibraryDocumentViewerPdfRobolectricTest {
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
        pdfRenderPort.pngBytes =
            requireNotNull(javaClass.getResourceAsStream("/library/fixture-page.png")).readBytes()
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
    fun `load PDF item renders first page and pages on demand without duplicates`() =
        runTest(testDispatcher.scheduler) {
            pdfRenderPort.pageCount = 3
            uploadPort.localFiles["file:///doc.pdf"] = byteArrayOf(37, 80, 68, 70)
            itemPort.seed(sampleItem(id = "pdf-1", mimeType = "application/pdf", localUri = "file:///doc.pdf"))
            viewModel.load("pdf-1")
            awaitState { viewModel.uiState.value?.content is LibraryDocumentContent.Pdf }

            val loaded = requireNotNull(viewModel.uiState.value)
            assertTrue(loaded.content is LibraryDocumentContent.Pdf)
            assertEquals(3, (loaded.content as? LibraryDocumentContent.Pdf)?.pageCount)
            assertEquals(OperationOutcomeKind.SUCCESS, telemetry.emittedOperationOutcomes.single().outcome)

            viewModel.onPdfPageRequested(2)
            viewModel.onPdfPageRequested(2)
            runCurrent()
            awaitState { pdfRenderPort.requests.count { it.pageIndex == 2 } == 1 }

            assertEquals(1, pdfRenderPort.requests.count { it.pageIndex == 2 })
            assertTrue(
                pdfRenderPort.requests.filter { it.pageIndex == 0 }.single().pdfBytes.contentEquals(byteArrayOf(37, 80, 68, 70)),
            )
        }

    @Test
    fun `toggle pin updates History pin on the item`() =
        runTest(testDispatcher.scheduler) {
            uploadPort.localFiles["file:///doc.pdf"] = byteArrayOf(37, 80, 68, 70)
            itemPort.seed(sampleItem(id = "doc-1", mimeType = "application/pdf", localUri = "file:///doc.pdf"))
            viewModel.load("doc-1")
            awaitState { viewModel.uiState.value?.content is LibraryDocumentContent.Pdf }

            viewModel.togglePinnedToHistory()
            runCurrent()

            assertTrue(requireNotNull(viewModel.uiState.value).pinnedToHistory)
            assertTrue(requireNotNull(itemPort.getItemById("doc-1")).pinnedToHistory)
        }

    @Test
    fun `docgen Office item renders its PDF rendition pages`() =
        runTest(testDispatcher.scheduler) {
            uploadPort.localFiles["file:///spec.docx"] = byteArrayOf(80, 75, 3, 4)
            itemPort.seed(
                sampleItem(
                    id = "docx-2",
                    mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    localUri = "",
                    documentJson = "{\"title\":\"Spec\"}",
                ),
            )
            viewModel.load("docx-2")
            awaitState { viewModel.uiState.value?.content is LibraryDocumentContent.Pdf }

            assertEquals(listOf("{\"title\":\"Spec\"}"), documentGenerator.pdfRequests)
            assertEquals(3, (requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Pdf)?.pageCount)
        }

    @Test
    fun `legacy docgen PDF without a local file renders from its stored document JSON`() =
        runTest(testDispatcher.scheduler) {
            // Shape written by Migration13To14 for pre-Library `documents` rows:
            // localUri blank, previewUri null, bytes only in documentJson (ENC-1314).
            val fixturePdf =
                requireNotNull(javaClass.getResourceAsStream("/library/fixture.pdf")).readBytes()
            documentGenerator.pdfBytes = fixturePdf
            pdfRenderPort.pageCount = 1
            itemPort.seed(
                sampleItem(
                    id = "legacy-1",
                    mimeType = "application/pdf",
                    localUri = "",
                    documentJson = "{\"title\":\"AI Model Releases: Week of June 22, 2026\"}",
                ),
            )

            viewModel.load("legacy-1")
            awaitState { viewModel.uiState.value?.content is LibraryDocumentContent.Pdf }

            assertEquals(listOf("{\"title\":\"AI Model Releases: Week of June 22, 2026\"}"), documentGenerator.pdfRequests)
            assertTrue(pdfRenderPort.requests.single().pdfBytes.contentEquals(fixturePdf))
            assertEquals(1, (requireNotNull(viewModel.uiState.value).content as? LibraryDocumentContent.Pdf)?.pageCount)
        }
}
