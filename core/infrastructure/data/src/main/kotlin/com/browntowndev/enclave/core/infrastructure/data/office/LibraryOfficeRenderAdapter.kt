package com.browntowndev.enclave.core.infrastructure.data.office

import com.browntowndev.enclave.application.port.repository.LibraryOfficeRenderPort
import com.browntowndev.enclave.application.port.repository.OfficeDocumentRenderResult
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.artifact.MimeType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure-Kotlin OOXML-to-HTML adapter for [LibraryOfficeRenderPort].
 * Runs off the main thread with zero external dependencies, strict zip-bomb/XXE
 * guards, and deterministic classification of legacy and encrypted OLE2 files.
 */
@Singleton
class LibraryOfficeRenderAdapter
    @Inject
    constructor() : LibraryOfficeRenderPort {
        override suspend fun renderToHtml(
            bytes: ByteArray,
            mimeType: String,
        ): OfficeDocumentRenderResult =
            withContext(Dispatchers.Default) {
                try {
                    when (val archive = readOoxmlArchive(bytes)) {
                        OoxmlArchiveResult.Ole2Encrypted -> OfficeDocumentRenderResult.PasswordProtected
                        OoxmlArchiveResult.Ole2Legacy -> OfficeDocumentRenderResult.UnsupportedLegacyFormat
                        OoxmlArchiveResult.Invalid -> {
                            DebugLog.w(TAG, "Office archive rejected as invalid for mimeType=$mimeType size=${bytes.size}")
                            OfficeDocumentRenderResult.InvalidOrCorrupt
                        }
                        is OoxmlArchiveResult.Loaded -> renderLoadedArchive(archive.entries, mimeType)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Office document render failed for mimeType=$mimeType", e)
                    OfficeDocumentRenderResult.InvalidOrCorrupt
                }
            }

        private fun renderLoadedArchive(
            entries: Map<String, ByteArray>,
            mimeType: String,
        ): OfficeDocumentRenderResult {
            val normalizedMime = mimeType.lowercase(Locale.ROOT).substringBefore(';').trim()
            val html =
                when {
                    entries.containsKey("word/document.xml") -> renderDocxToHtml(entries)
                    entries.containsKey("xl/workbook.xml") -> renderXlsxToHtml(entries)
                    entries.containsKey("ppt/presentation.xml") -> renderPptxToHtml(entries)
                    normalizedMime == MimeType.WORD.value -> renderDocxToHtml(entries)
                    normalizedMime == MimeType.EXCEL.value -> renderXlsxToHtml(entries)
                    normalizedMime == MimeType.POWERPOINT.value -> renderPptxToHtml(entries)
                    else -> null
                }
            return if (html != null) {
                OfficeDocumentRenderResult.Rendered(html)
            } else {
                DebugLog.w(TAG, "Office renderer produced null HTML for mimeType=$normalizedMime entries=${entries.size}")
                OfficeDocumentRenderResult.InvalidOrCorrupt
            }
        }

        private companion object {
            const val TAG: String = "LibraryOfficeRenderAdapter"
        }
    }
