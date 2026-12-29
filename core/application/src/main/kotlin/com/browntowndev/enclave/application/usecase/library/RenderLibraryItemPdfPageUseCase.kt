package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.repository.LibraryPdfRenderPort
import com.browntowndev.enclave.application.port.repository.PdfPageRender
import javax.inject.Inject

/** Renders one decrypted PDF page for the paged viewer (ENC-1088). */
class RenderLibraryItemPdfPageUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
        private val pdfRenderPort: LibraryPdfRenderPort,
    ) {
        suspend operator fun invoke(
            itemId: String,
            pageIndex: Int,
        ): PdfPageRender? {
            val item = itemPort.getItemById(itemId) ?: return null
            if (item.localUri.isBlank()) return null
            return pdfRenderPort.renderPage(item.localUri, pageIndex)
        }
    }
