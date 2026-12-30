package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.docgen.DocumentGeneratorPort
import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.repository.LibraryPdfRenderPort
import com.browntowndev.enclave.application.port.repository.PdfPageRender
import com.browntowndev.enclave.application.port.sync.LibraryBlobUploadSyncPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** Bounds mirrored from the ENC-1278 preview rendition so viewer opens stay finite. */
private const val MAX_DOCUMENT_JSON_BYTES: Int = 4 * 1024 * 1024
private const val DOCUMENT_JSON_TIMEOUT_MS: Long = 15_000L

/**
 * Renders one decrypted PDF page for the paged viewer (ENC-1088).
 *
 * Byte resolution is the one shared path (ENC-1314): items with a local file
 * read decrypted bytes through [LibraryBlobUploadSyncPort], the same path the
 * HTML viewer and in-chat export use. Legacy docgen items migrated from the
 * pre-Library `documents` table (Migration13To14) carry no `localUri`; their
 * bytes are regenerated from the stored `documentJson` through
 * [DocumentGeneratorPort], the same rendition the in-chat export produces.
 * Resolved bytes are cached per item source so paging a long PDF regenerates
 * nothing.
 */
class RenderLibraryItemPdfPageUseCase
    @Inject
    constructor(
        private val itemPort: LibraryItemPort,
        private val blobPort: LibraryBlobUploadSyncPort,
        private val documentGenerator: DocumentGeneratorPort,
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
            val bytes = resolveBytes(item.id, item.localUri, item.documentJson) ?: return null
            return pdfRenderPort.renderPage(bytes, pageIndex)
        }

        private suspend fun resolveBytes(
            itemId: String,
            localUri: String,
            documentJson: String?,
        ): ByteArray? {
            val sourceKey = localUri.ifBlank { "docgen:${documentJson?.length}:${documentJson?.hashCode()}" }
            cacheMutex.withLock {
                if (cachedItemId == itemId && cachedSourceKey == sourceKey) {
                    cachedBytes?.let { return it }
                }
            }
            val bytes =
                when {
                    localUri.isNotBlank() -> readLocalBytes(localUri)
                    !documentJson.isNullOrBlank() -> generatePdfBytes(documentJson)
                    else -> null
                } ?: return null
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

        private suspend fun generatePdfBytes(documentJson: String): ByteArray? {
            if (documentJson.toByteArray(Charsets.UTF_8).size > MAX_DOCUMENT_JSON_BYTES) return null
            return try {
                withTimeoutOrNull(DOCUMENT_JSON_TIMEOUT_MS) {
                    documentGenerator.generatePdfDocument(documentJson).getOrNull()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }
