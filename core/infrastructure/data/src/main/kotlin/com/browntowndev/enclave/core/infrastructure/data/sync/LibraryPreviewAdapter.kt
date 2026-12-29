package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import com.browntowndev.enclave.application.port.sync.LibraryBlobDownloadSyncPort
import com.browntowndev.enclave.application.port.repository.LibraryPreviewOutcome
import com.browntowndev.enclave.application.port.repository.LibraryPreviewPort
import com.browntowndev.enclave.application.port.repository.LibraryPreviewRequest
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.readEncryptedLocalUriBytes
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryPreviewKind
import com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Immutable per-kind preview renderers (ENC-1089). Production instances come
 * from `DataSyncProvidesModule`; tests inject fakes through the constructor.
 * Each renderer returns PNG bytes, or null when the content cannot render.
 */
class LibraryPreviewRenderers(
    val imagePreview: (ByteArray) -> ByteArray?,
    val videoFrame: (ByteArray) -> ByteArray?,
    val pdfPage: (ByteArray) -> ByteArray?,
    val htmlSnapshot: suspend (String) -> ByteArray?,
    val documentJson: suspend (String) -> ByteArray?,
)

/**
 * [LibraryPreviewPort] adapter (ENC-1089): the one preview-production entry
 * point. Reads the decrypted primary bytes, renders per
 * [LibraryPreviewPolicy], stores the PNG through [LibraryBlobDownloadSyncPort] (same
 * encrypted `library_previews/` home cloud downloads use), or stores a text
 * excerpt. Locked, missing, and corrupt content yields
 * [LibraryPreviewOutcome.TypeTile]; this adapter never throws for content
 * failures.
 */
@Singleton
class LibraryPreviewAdapter
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val mediaStore: EncryptedMediaFileStore,
        private val cloudSyncPort: LibraryBlobDownloadSyncPort,
        private val libraryItemSyncDao: LibraryItemSyncDao,
        private val healer: SensitivePersistenceSelfHealer,
        private val loggingPort: LoggingPort,
        private val renderers: LibraryPreviewRenderers,
    ) : LibraryPreviewPort {
        override suspend fun generatePreview(request: LibraryPreviewRequest): LibraryPreviewOutcome =
            try {
                produce(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                loggingPort.warning(TAG, "Library preview generation failed for ${request.item.id}", e)
                LibraryPreviewOutcome.TypeTile
            }

        private suspend fun produce(request: LibraryPreviewRequest): LibraryPreviewOutcome {
            val item = request.item
            val kind = LibraryPreviewPolicy.kindFor(item, hasSidecarPreview = request.sidecarPreviewBytes != null)
            val pngBytes = renderKindPreview(request, kind) ?: return excerptOutcome(item, kind)
            cloudSyncPort.materializeDownloadedPreview(item.id, pngBytes)
            return LibraryPreviewOutcome.Asset(previewUriFor(item.id))
        }

        private suspend fun renderKindPreview(
            request: LibraryPreviewRequest,
            kind: LibraryPreviewKind,
        ): ByteArray? {
            val item = request.item
            val documentJson = item.documentJson
            // Docgen Office twin (ENC-1278): page 1 of the PDF rendition of
            // `documentJson` is the preview source, never the Office bytes.
            // A null or failed rendition stays a type tile for these items.
            if (request.sidecarPreviewBytes == null && LibraryPreviewPolicy.needsDocumentJsonPdfPreview(item)) {
                return documentJsonPreviewPng(documentJson)
            }
            if (item.localUri.isBlank() && !documentJson.isNullOrBlank()) {
                return renderers.documentJson(documentJson)
            }
            if (kind == LibraryPreviewKind.TEXT_EXCERPT || kind == LibraryPreviewKind.TYPE_TILE) return null
            val sourceBytes = request.sidecarPreviewBytes ?: readLocalBytes(item.localUri) ?: return null
            return when (kind) {
                LibraryPreviewKind.IMAGE_THUMBNAIL ->
                    withContext(Dispatchers.IO) { renderers.imagePreview(sourceBytes) }

                LibraryPreviewKind.VIDEO_FRAME ->
                    withContext(Dispatchers.IO) { renderers.videoFrame(sourceBytes) }

                LibraryPreviewKind.PDF_PAGE ->
                    withContext(Dispatchers.IO) { renderers.pdfPage(sourceBytes) }

                LibraryPreviewKind.HTML_SNAPSHOT -> renderers.htmlSnapshot(sourceBytes.toString(Charsets.UTF_8))
                else -> null
            }
        }

        private suspend fun documentJsonPreviewPng(documentJson: String?): ByteArray? {
            if (documentJson.isNullOrBlank()) return null
            return try {
                renderers.documentJson(documentJson)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Rendition failure degrades to the type tile; the message
                // may embed document content, so it is not logged.
                null
            }
        }

        private suspend fun excerptOutcome(
            item: LibraryItem,
            kind: LibraryPreviewKind,
        ): LibraryPreviewOutcome {
            if (kind != LibraryPreviewKind.TEXT_EXCERPT) return LibraryPreviewOutcome.TypeTile
            val bytes = readLocalBytes(item.localUri) ?: return LibraryPreviewOutcome.TypeTile
            val excerpt = LibraryPreviewPolicy.previewLinesFromText(
                        bytes.toString(Charsets.UTF_8),
                        markdown =
                            LibraryPreviewPolicy.textFamilyForMimeType(item.mimeType) ==
                                com.browntowndev.enclave.domain.model.library.LibraryTextFamily.MARKDOWN,
                    ) ?: return LibraryPreviewOutcome.TypeTile
            storeExcerpt(item.id, excerpt)
            return LibraryPreviewOutcome.TextExcerpt(excerpt)
        }

        private suspend fun readLocalBytes(localUri: String): ByteArray? {
            if (localUri.isBlank()) return null
            return readEncryptedLocalUriBytes(context, mediaStore, localUri, throwOnUnreadable = false)
        }

        private suspend fun storeExcerpt(
            itemId: String,
            excerpt: String,
        ) {
            val encrypted =
                LibraryLegacyAadRegistry.encryptField(
                    healer = healer,
                    binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "extractedText", itemId),
                    value = excerpt,
                ) ?: excerpt
            libraryItemSyncDao.updateExtractedText(itemId, encrypted)
        }

        private fun previewUriFor(itemId: String): String = "file://${libraryPreviewFile(context.filesDir, itemId).absolutePath}"

        private companion object {
            const val TAG: String = "LibraryPreviewAdapter"
        }
    }
