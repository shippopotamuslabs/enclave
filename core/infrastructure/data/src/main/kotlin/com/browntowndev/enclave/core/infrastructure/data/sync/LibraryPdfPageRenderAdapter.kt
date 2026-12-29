package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import com.browntowndev.enclave.application.port.repository.LibraryPdfRenderPort
import com.browntowndev.enclave.application.port.repository.PdfPageRender
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.library.toDomain
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.readEncryptedLocalUriBytes
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Viewer page render size: sharper than card previews, bounded for memory. */
private const val PDF_VIEWER_MAX_DIMENSION_PX: Int = 1024

/**
 * [LibraryPdfRenderPort] adapter (ENC-1088): decrypts the item bytes and
 * renders one PDF page to PNG on IO. Missing, locked, or corrupt content
 * yields null so the viewer degrades to its preview tile.
 */
@Singleton
class LibraryPdfPageRenderAdapter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val mediaStore: EncryptedMediaFileStore,
        private val libraryItemDao: LibraryItemDao,
        private val healer: SensitivePersistenceSelfHealer,
    ) : LibraryPdfRenderPort {
        override suspend fun renderPage(
            itemId: String,
            pageIndex: Int,
        ): PdfPageRender? {
            val entity = libraryItemDao.getItemById(itemId) ?: return null
            val item = SensitiveEntityFieldEncryptors.decrypt(entity, healer, null).toDomain()
            if (item.localUri.isBlank()) return null
            val bytes =
                readEncryptedLocalUriBytes(context, mediaStore, item.localUri, throwOnUnreadable = false) ?: return null
            val rendered =
                withContext(Dispatchers.IO) {
                    renderPdfPage(context.cacheDir, bytes, pageIndex, PDF_VIEWER_MAX_DIMENSION_PX)
                } ?: return null
            return PdfPageRender(pngBytes = rendered.pngBytes, pageCount = rendered.pageCount)
        }
    }
