package com.browntowndev.enclave.feature.studio

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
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
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-1314 proof: a fixture PDF (library/fixture.pdf) renders its page into
 * the detail screen — page content shows, the placeholder tile does not —
 * and an unloadable document shows the named error state instead.
 *
 * Robolectric cannot run the live PdfRenderer (see LibraryPreviewRenderersTest),
 * so the fake render port returns fixture-page.png, the pdftoppm render of
 * the same fixture PDF bytes the production adapter would rasterize.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class LibraryDocumentViewerRobolectricTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    private val itemPort = FakeLibraryItemPort()
    private val uploadPort = FakeLibraryBlobUploadSyncPort()
    private val statePort = FakeLibraryItemStatePort()
    private val pdfRenderPort = FakeLibraryPdfRenderPort()
    private val documentGenerator = FakeDocumentGeneratorPort()
    private val telemetry = FakeTelemetry()

    private lateinit var viewModel: LibraryDocumentViewerViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel =
            LibraryDocumentViewerViewModel(
                itemDeps =
                    LibraryDocumentViewerItemDeps(
                        getLibraryItemById = GetLibraryItemByIdUseCase(itemPort),
                        readLibraryItemBytes = ReadLibraryItemBytesUseCase(itemPort, uploadPort),
                        renderPdfPage = RenderLibraryItemPdfPageUseCase(itemPort, uploadPort, documentGenerator, pdfRenderPort),
                        shareStudioMedia = ShareStudioMediaUseCase(FakeShareMediaPort()),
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
    fun fixturePdfRendersPageContentIntoDetailScreen() {
        val fixturePdf = requireNotNull(javaClass.getResourceAsStream("/library/fixture.pdf")).readBytes()
        val fixturePagePng = requireNotNull(javaClass.getResourceAsStream("/library/fixture-page.png")).readBytes()
        uploadPort.localFiles["file:///fixture.pdf"] = fixturePdf
        pdfRenderPort.pageCount = 1
        pdfRenderPort.pngBytes = fixturePagePng
        itemPort.seed(
            LibraryItem(
                id = "pdf-1",
                title = "AI Model Releases: Week of June 22, 2026",
                mimeType = "application/pdf",
                segment = LibrarySegment.DOCUMENTS,
                createdAt = 100L,
                modifiedAt = 200L,
                provenance = LibraryProvenance(sourceKind = LibrarySourceKind.DOCGEN, sessionId = "session-1"),
                localUri = "file:///fixture.pdf",
            ),
        )

        viewModel.load("pdf-1")
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value?.content is LibraryDocumentContent.Pdf
        }
        val state = requireNotNull(viewModel.uiState.value)
        val pdf = state.content as LibraryDocumentContent.Pdf
        assertTrue(pdf.pdfPages[0] != null, "first page must decode to a bitmap")

        composeExtension.setContent {
            EnclaveTheme {
                LibraryDocumentViewerContent(state = state, callbacks = LibraryDocumentViewerCallbacks())
            }
        }

        composeExtension.onAllNodesWithContentDescription("Page 1").assertCountEquals(1)
        composeExtension.onNodeWithContentDescription("Page 1").assertIsDisplayed()
        composeExtension.onNodeWithText("AI Model Releases: Week of June 22, 2026").assertIsDisplayed()
        composeExtension.onNodeWithText("No preview available").assertDoesNotExist()
        assertTrue(pdfRenderPort.requests.single().pdfBytes.contentEquals(fixturePdf))
    }

    @Test
    fun unloadableDocumentShowsNamedErrorState() {
        pdfRenderPort.returnsNull = true
        uploadPort.localFiles["file:///broken.pdf"] = byteArrayOf(1, 2, 3)
        itemPort.seed(
            LibraryItem(
                id = "pdf-broken",
                title = "Broken.pdf",
                mimeType = "application/pdf",
                segment = LibrarySegment.DOCUMENTS,
                createdAt = 100L,
                modifiedAt = 200L,
                provenance = LibraryProvenance(sourceKind = LibrarySourceKind.DOCGEN, sessionId = "session-1"),
                localUri = "file:///broken.pdf",
            ),
        )

        viewModel.load("pdf-broken")
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value?.content is LibraryDocumentContent.Error
        }
        val state = requireNotNull(viewModel.uiState.value)

        composeExtension.setContent {
            EnclaveTheme {
                LibraryDocumentViewerContent(state = state, callbacks = LibraryDocumentViewerCallbacks())
            }
        }

        composeExtension
            .onNodeWithText("This PDF could not be opened. Its file may be missing or damaged.")
            .assertIsDisplayed()
        composeExtension.onAllNodesWithContentDescription("Page 1").assertCountEquals(0)
        composeExtension.onNodeWithText("No preview available").assertDoesNotExist()
    }
}
