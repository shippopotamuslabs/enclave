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
 * Runs ingest preview production for one item (ENC-1089). Idempotent for
 * current-stamp assets: an item that already carries one (or an excerpt)
 * returns it without touching the renderer; stale-stamp assets regenerate
 * lazily (ENC-1280). A preview failure never fails ingest: the outcome degrades to
 * [LibraryPreviewOutcome.TypeTile].
 */
class GenerateLibraryPreviewUseCase
    @Inject
    constructor(
        private val previewPort: LibraryPreviewPort,
    ) {
        /**
         * True when [item] still lacks the preview a detail open should backfill
         * (ENC-1278 twin, or a stale-stamp asset from older renderers, ENC-1280).
         */
        fun needsPreviewBackfill(item: LibraryItem): Boolean =
            (!LibraryPreviewPolicy.hasCurrentPreviewAsset(item) && LibraryPreviewPolicy.needsDocumentJsonPdfPreview(item)) ||
                (LibraryPreviewPolicy.kindForMimeType(item.mimeType) == LibraryPreviewKind.TEXT_EXCERPT &&
                    LibraryPreviewPolicy.excerptNeedsRegeneration(item.extractedText))

        suspend operator fun invoke(
            item: LibraryItem,
            sidecarPreviewBytes: ByteArray? = null,
        ): LibraryPreviewOutcome {
            val existingPreviewUri = item.previewUri
            // A paired sidecar (ENC-1091) always re-renders: the twin is
            // fresher than any stored asset from the previous file version.
            if (sidecarPreviewBytes == null && !existingPreviewUri.isNullOrBlank() &&
                LibraryPreviewPolicy.hasCurrentPreviewAsset(item)
            ) {
                return LibraryPreviewOutcome.Asset(existingPreviewUri)
            }
            val kind = LibraryPreviewPolicy.kindFor(item, hasSidecarPreview = sidecarPreviewBytes != null)
            val existingExcerpt = item.extractedText
            if (kind == LibraryPreviewKind.TEXT_EXCERPT && !existingExcerpt.isNullOrBlank() &&
                !LibraryPreviewPolicy.excerptNeedsRegeneration(existingExcerpt)
            ) {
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
