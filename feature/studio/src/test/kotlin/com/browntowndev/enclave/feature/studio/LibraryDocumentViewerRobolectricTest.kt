package com.browntowndev.enclave.feature.studio

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.browntowndev.enclave.application.port.repository.OfficeDocumentRenderResult
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.artifact.MimeType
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
 * ENC-1314 / ENC-1486 proof: fixture PDF and DOCX documents render into the
 * detail screen without placeholder tiles, while unloadable documents show the
 * named error state.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class LibraryDocumentViewerRobolectricTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    private val harness = LibraryDocumentViewerTestHarness()
    private lateinit var viewModel: LibraryDocumentViewerViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel = harness.createViewModel()
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun fixturePdfRendersPageContentIntoDetailScreen() {
        val fixturePdf = requireNotNull(javaClass.getResourceAsStream("/library/fixture.pdf")).readBytes()
        val fixturePagePng = requireNotNull(javaClass.getResourceAsStream("/library/fixture-page.png")).readBytes()
        harness.uploadPort.localFiles["file:///fixture.pdf"] = fixturePdf
        harness.pdfRenderPort.pageCount = 1
        harness.pdfRenderPort.pngBytes = fixturePagePng
        harness.itemPort.seed(
            LibraryItem(
                id = "pdf-1",
                title = "AI Model Releases: Week of June 22, 2026",
                mimeType = "application/pdf",
                segment = LibrarySegment.DOCUMENTS,
                createdAt = 100L,
                modifiedAt = 200L,
                provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "session-1"),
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
        assertTrue(harness.pdfRenderPort.requests.single().pdfBytes.contentEquals(fixturePdf))
    }

    @Test
    fun docxDocumentLoadsIntoOfficeViewerWithoutErrorState() {
        val docxBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        harness.uploadPort.localFiles["file:///quarterly.docx"] = docxBytes
        harness.officeRenderPort.result =
            OfficeDocumentRenderResult.Rendered("<!DOCTYPE html><html><head></head><body><h1>Quarterly</h1></body></html>")
        harness.itemPort.seed(
            LibraryItem(
                id = "docx-1",
                title = "Quarterly.docx",
                mimeType = MimeType.WORD.value,
                segment = LibrarySegment.DOCUMENTS,
                createdAt = 100L,
                modifiedAt = 200L,
                provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "session-1"),
                localUri = "file:///quarterly.docx",
            ),
        )

        viewModel.load("docx-1")
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value?.content is LibraryDocumentContent.Office
        }
        val state = requireNotNull(viewModel.uiState.value)

        composeExtension.setContent {
            EnclaveTheme {
                LibraryDocumentViewerContent(state = state, callbacks = LibraryDocumentViewerCallbacks())
            }
        }

        composeExtension.onNodeWithText("Quarterly.docx").assertIsDisplayed()
        composeExtension.onNodeWithText("This document type cannot be opened here.").assertDoesNotExist()
        assertTrue(harness.officeRenderPort.requests.single().bytes.contentEquals(docxBytes))
    }

    @Test
    fun unloadableDocumentShowsNamedErrorState() {
        harness.pdfRenderPort.returnsNull = true
        harness.uploadPort.localFiles["file:///broken.pdf"] = byteArrayOf(1, 2, 3)
        harness.itemPort.seed(
            LibraryItem(
                id = "pdf-broken",
                title = "Broken.pdf",
                mimeType = "application/pdf",
                segment = LibrarySegment.DOCUMENTS,
                createdAt = 100L,
                modifiedAt = 200L,
                provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "session-1"),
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
