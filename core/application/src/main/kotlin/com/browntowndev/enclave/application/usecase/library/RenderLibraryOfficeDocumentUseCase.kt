package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.repository.LibraryOfficeRenderPort
import com.browntowndev.enclave.application.port.repository.OfficeDocumentRenderResult
import com.browntowndev.enclave.application.port.sync.LibraryBlobUploadSyncPort
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Resolves decrypted bytes for one Office Library item and converts it to
 * script-free HTML for the fullscreen document viewer (ENC-1486).
 */
class RenderLibraryOfficeDocumentUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
        private val blobPort: LibraryBlobUploadSyncPort,
        private val officeRenderPort: LibraryOfficeRenderPort,
    ) {
        suspend operator fun invoke(itemId: String): OfficeDocumentRenderResult? {
            val item = itemPort.getItemById(itemId) ?: return null
            if (item.localUri.isBlank()) return null
            val bytes = readLocalBytes(item.localUri) ?: return null
            return officeRenderPort.renderToHtml(bytes, item.mimeType)
        }

        private suspend fun readLocalBytes(localUri: String): ByteArray? =
            try {
                blobPort.readLocalFileBytes(localUri)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
    }
