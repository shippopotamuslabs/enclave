package com.browntowndev.enclave.core.infrastructure.data.office

import com.browntowndev.enclave.application.port.repository.LibraryOfficeRenderPort
import com.browntowndev.enclave.application.port.repository.OfficeDocumentRenderResult
import com.browntowndev.enclave.domain.model.artifact.MimeType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure-Kotlin OOXML-to-HTML adapter for [LibraryOfficeRenderPort] (ENC-1486).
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
                        OoxmlArchiveResult.Invalid -> OfficeDocumentRenderResult.InvalidOrCorrupt
                        is OoxmlArchiveResult.Loaded -> renderLoadedArchive(archive.entries, mimeType)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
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
                OfficeDocumentRenderResult.InvalidOrCorrupt
            }
        }
    }
