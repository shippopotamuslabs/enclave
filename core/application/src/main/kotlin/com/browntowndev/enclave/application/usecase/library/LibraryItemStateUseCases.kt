package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.sync.LibraryBlobUploadSyncPort
import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.repository.LibraryItemStatePort
import com.browntowndev.enclave.application.port.repository.LibraryPdfRenderPort
import com.browntowndev.enclave.application.port.repository.PdfPageRender
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import javax.inject.Inject

/** Reads the persisted interactive state for one living document (ENC-1088). */
class GetLibraryItemInteractiveStateUseCase
    @Inject
    constructor(
        private val statePort: LibraryItemStatePort,
    ) {
        suspend operator fun invoke(itemId: String): LibraryItemState? = statePort.getState(itemId)
    }

/**
 * Persists interactive state written through the viewer bridge (ENC-1088).
 * Returns false when a newer-or-equal record already won (last-write-wins).
 */
class SaveLibraryItemInteractiveStateUseCase
    @Inject
    constructor(
        private val statePort: LibraryItemStatePort,
    ) {
        suspend operator fun invoke(state: LibraryItemState): Boolean = statePort.saveState(state)
    }

/** Reads the decrypted primary bytes of one Library item for the viewer (ENC-1088). */
class ReadLibraryItemBytesUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
        private val cloudSyncPort: LibraryBlobUploadSyncPort,
    ) {
        suspend operator fun invoke(itemId: String): ByteArray? {
            val item = itemPort.getItemById(itemId) ?: return null
            if (item.localUri.isBlank()) return null
            return cloudSyncPort.readLocalFileBytes(item.localUri)
        }
    }

/** Renders one decrypted PDF page for the paged viewer (ENC-1088). */
class RenderLibraryItemPdfPageUseCase
    @Inject
    constructor(
        private val pdfRenderPort: LibraryPdfRenderPort,
    ) {
        suspend operator fun invoke(
            itemId: String,
            pageIndex: Int,
        ): PdfPageRender? = pdfRenderPort.renderPage(itemId, pageIndex)
    }
