package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.repository.LibraryPdfRenderPort
import com.browntowndev.enclave.application.port.repository.PdfPageRender
import com.browntowndev.enclave.application.port.sync.LibraryBlobUploadSyncPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

/**
 * Renders one decrypted PDF page for the paged viewer (ENC-1088).
 *
 * Byte resolution is the one shared path (ENC-1314): items with a local file
 * read decrypted bytes through [LibraryBlobUploadSyncPort], the same path the
 * HTML viewer uses. Resolved bytes are cached per item source so paging a
 * long PDF reads the file once.
 */
class RenderLibraryItemPdfPageUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
        private val blobPort: LibraryBlobUploadSyncPort,
        private val pdfRenderPort: LibraryPdfRenderPort,
    ) {
        private val cacheMutex = Mutex()
        private var cachedItemId: String? = null
        private var cachedSourceKey: String? = null
        private var cachedBytes: ByteArray? = null

        suspend operator fun invoke(
            itemId: String,
            pageIndex: Int,
        ): PdfPageRender? {
            val item = itemPort.getItemById(itemId) ?: return null
            val bytes = resolveBytes(item.id, item.localUri) ?: return null
            return pdfRenderPort.renderPage(bytes, pageIndex)
        }

        private suspend fun resolveBytes(
            itemId: String,
            localUri: String,
        ): ByteArray? {
            if (localUri.isBlank()) return null
            val sourceKey = localUri
            cacheMutex.withLock {
                if (cachedItemId == itemId && cachedSourceKey == sourceKey) {
                    cachedBytes?.let { return it }
                }
            }
            val bytes = readLocalBytes(localUri) ?: return null
            cacheMutex.withLock {
                cachedItemId = itemId
                cachedSourceKey = sourceKey
                cachedBytes = bytes
            }
            return bytes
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
