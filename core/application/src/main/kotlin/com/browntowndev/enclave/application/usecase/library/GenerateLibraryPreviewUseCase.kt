package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.repository.LibraryPreviewOutcome
import com.browntowndev.enclave.application.port.repository.LibraryPreviewPort
import com.browntowndev.enclave.application.port.repository.LibraryPreviewRequest
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryPreviewKind
import com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Runs ingest preview production for one item (ENC-1089). Idempotent: an item
 * that already carries a preview asset or excerpt returns it without touching
 * the renderer. A preview failure never fails ingest: the outcome degrades to
 * [LibraryPreviewOutcome.TypeTile].
 */
class GenerateLibraryPreviewUseCase
    @Inject
    constructor(
        private val previewPort: LibraryPreviewPort,
    ) {
        /** True when [item] still lacks the preview a detail open should backfill (ENC-1278). */
        fun needsPreviewBackfill(item: LibraryItem): Boolean =
            item.previewUri.isNullOrBlank() && LibraryPreviewPolicy.needsDocumentJsonPdfPreview(item)

        suspend operator fun invoke(
            item: LibraryItem,
            sidecarPreviewBytes: ByteArray? = null,
        ): LibraryPreviewOutcome {
            val existingPreviewUri = item.previewUri
            if (!existingPreviewUri.isNullOrBlank()) {
                return LibraryPreviewOutcome.Asset(existingPreviewUri)
            }
            val kind = LibraryPreviewPolicy.kindFor(item, hasSidecarPreview = sidecarPreviewBytes != null)
            val existingExcerpt = item.extractedText
            if (kind == LibraryPreviewKind.TEXT_EXCERPT && !existingExcerpt.isNullOrBlank()) {
                return LibraryPreviewOutcome.TextExcerpt(existingExcerpt)
            }
            return try {
                previewPort.generatePreview(
                    LibraryPreviewRequest(item = item, sidecarPreviewBytes = sidecarPreviewBytes),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                LibraryPreviewOutcome.TypeTile
            }
        }
    }
