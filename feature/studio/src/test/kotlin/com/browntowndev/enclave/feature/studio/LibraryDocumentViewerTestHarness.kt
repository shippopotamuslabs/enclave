package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.library.GetLibraryItemByIdUseCase
import com.browntowndev.enclave.application.usecase.library.GetLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.application.usecase.library.ReadLibraryItemBytesUseCase
import com.browntowndev.enclave.application.usecase.library.RenderLibraryItemPdfPageUseCase
import com.browntowndev.enclave.application.usecase.library.RenderLibraryOfficeDocumentUseCase
import com.browntowndev.enclave.application.usecase.library.SaveLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.application.usecase.library.SetLibraryItemPinnedToHistoryUseCase
import com.browntowndev.enclave.application.usecase.studio.ShareStudioMediaUseCase
import com.browntowndev.enclave.core.testing.FakeLibraryBlobUploadSyncPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemStatePort
import com.browntowndev.enclave.core.testing.FakeLibraryOfficeRenderPort
import com.browntowndev.enclave.core.testing.FakeLibraryPdfRenderPort
import com.browntowndev.enclave.core.testing.FakeShareMediaPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind

/** Shared fake ports and ViewModel builder for LibraryDocumentViewer tests (ENC-1486). */
internal class LibraryDocumentViewerTestHarness {
    val itemPort = FakeLibraryItemPort()
    val uploadPort = FakeLibraryBlobUploadSyncPort()
    val statePort = FakeLibraryItemStatePort()
    val pdfRenderPort = FakeLibraryPdfRenderPort()
    val officeRenderPort = FakeLibraryOfficeRenderPort()
    val telemetry = FakeTelemetry()
    val sharePort = FakeShareMediaPort()

    fun createViewModel(): LibraryDocumentViewerViewModel =
        LibraryDocumentViewerViewModel(
            itemDeps =
                LibraryDocumentViewerItemDeps(
                    getLibraryItemById = GetLibraryItemByIdUseCase(itemPort),
                    readLibraryItemBytes = ReadLibraryItemBytesUseCase(itemPort, uploadPort),
                    renderPdfPage = RenderLibraryItemPdfPageUseCase(itemPort, uploadPort, pdfRenderPort),
                    renderOfficeDocument = RenderLibraryOfficeDocumentUseCase(itemPort, uploadPort, officeRenderPort),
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

internal fun sampleItem(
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
