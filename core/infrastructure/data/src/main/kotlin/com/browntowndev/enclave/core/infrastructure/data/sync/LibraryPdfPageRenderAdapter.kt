package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import com.browntowndev.enclave.application.port.repository.LibraryPdfRenderPort
import com.browntowndev.enclave.application.port.repository.PdfPageRender
import com.browntowndev.enclave.application.port.sync.LibraryBlobUploadSyncPort
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Viewer page render size cap in pixels; pages never upscale past their own size. */
private const val PDF_VIEWER_MAX_DIMENSION_PX: Int = 1024

/**
 * [LibraryPdfRenderPort] adapter (ENC-1088): reads decrypted bytes through
 * the same upload-sync read path the HTML viewer uses, caches the last
 * decrypted file in memory, and renders one PDF page to PNG on IO.
 * Missing, locked, or corrupt content yields null so the viewer degrades
 * to its preview tile.
 */
@Singleton
class LibraryPdfPageRenderAdapter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val uploadSyncPort: LibraryBlobUploadSyncPort,
    ) : LibraryPdfRenderPort {
        private var cachedLocalUri: String? = null
        private var cachedBytes: ByteArray? = null

        override suspend fun renderPage(
            localUri: String,
            pageIndex: Int,
        ): PdfPageRender? {
            val bytes = decryptedBytes(localUri) ?: return null
            val rendered =
                withContext(Dispatchers.IO) {
                    renderPdfPage(
                        cacheDir = context.cacheDir,
                        bytes = bytes,
                        pageIndex = pageIndex,
                        maxDimensionPx = PDF_VIEWER_MAX_DIMENSION_PX,
                        allowUpscale = false,
                    )
                } ?: return null
            return PdfPageRender(pngBytes = rendered.pngBytes, pageCount = rendered.pageCount)
        }

        private suspend fun decryptedBytes(localUri: String): ByteArray? {
            synchronized(this) {
                if (cachedLocalUri == localUri) {
                    cachedBytes?.let { return it }
                }
            }
            val bytes =
                try {
                    uploadSyncPort.readLocalFileBytes(localUri)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } ?: return null
            synchronized(this) {
                cachedLocalUri = localUri
                cachedBytes = bytes
            }
            return bytes
        }
    }
