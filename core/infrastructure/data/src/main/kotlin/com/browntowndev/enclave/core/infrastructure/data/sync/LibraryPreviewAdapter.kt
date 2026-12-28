package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import com.browntowndev.enclave.application.port.repository.LibraryCloudSyncPort
import com.browntowndev.enclave.application.port.repository.LibraryPreviewOutcome
import com.browntowndev.enclave.application.port.repository.LibraryPreviewPort
import com.browntowndev.enclave.application.port.repository.LibraryPreviewRequest
import com.browntowndev.enclave.core.docgen.generatePdf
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
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [LibraryPreviewPort] adapter (ENC-1089): the one preview-production entry
 * point. Reads the decrypted primary bytes, renders per
 * [LibraryPreviewPolicy], stores the PNG through [LibraryCloudSyncPort] (same
 * encrypted `library_previews/` home cloud downloads use), or stores a text
 * excerpt. Locked, missing, and corrupt content yields
 * [LibraryPreviewOutcome.TypeTile]; this adapter never throws for content
 * failures.
 */
@Singleton
class LibraryPreviewAdapter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val mediaStore: EncryptedMediaFileStore,
        private val cloudSyncPort: LibraryCloudSyncPort,
        private val libraryItemSyncDao: LibraryItemSyncDao,
        private val healer: SensitivePersistenceSelfHealer,
        private val loggingPort: LoggingPort,
    ) : LibraryPreviewPort {
        // Renderer seams: production defaults are the Android renderers in
        // LibraryPreviewRenderers.kt; unit tests substitute fakes.
        internal var imagePreviewRenderer: (ByteArray) -> ByteArray? = ::decodeImagePreviewPng

        internal var videoFrameRenderer: (ByteArray) -> ByteArray? = { bytes ->
            videoFramePreviewPng(context.cacheDir, bytes)
        }

        internal var pdfPageRenderer: (ByteArray) -> ByteArray? = { bytes ->
            pdfPagePreviewPng(context.cacheDir, bytes)
        }

        internal var htmlSnapshotRenderer: suspend (String) -> ByteArray? = { html ->
            htmlSnapshotPreviewPng(context, html)
        }

        internal var documentJsonRenderer: suspend (String) -> ByteArray? = { documentJson ->
            renderDocumentJsonPreview(documentJson)
        }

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
            val kind = LibraryPreviewPolicy.kindFor(item.mimeType, hasSidecarPreview = request.sidecarPreviewBytes != null)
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
            if (item.localUri.isBlank() && !documentJson.isNullOrBlank()) {
                return documentJsonRenderer(documentJson)
            }
            if (kind == LibraryPreviewKind.TEXT_EXCERPT || kind == LibraryPreviewKind.TYPE_TILE) return null
            val sourceBytes = request.sidecarPreviewBytes ?: readLocalBytes(item.localUri) ?: return null
            return when (kind) {
                LibraryPreviewKind.IMAGE_THUMBNAIL -> imagePreviewRenderer(sourceBytes)
                LibraryPreviewKind.VIDEO_FRAME -> videoFrameRenderer(sourceBytes)
                LibraryPreviewKind.PDF_PAGE -> pdfPageRenderer(sourceBytes)
                LibraryPreviewKind.HTML_SNAPSHOT -> htmlSnapshotRenderer(sourceBytes.toString(Charsets.UTF_8))
                LibraryPreviewKind.TEXT_EXCERPT, LibraryPreviewKind.TYPE_TILE -> null
            }
        }

        private suspend fun excerptOutcome(
            item: LibraryItem,
            kind: LibraryPreviewKind,
        ): LibraryPreviewOutcome {
            if (kind != LibraryPreviewKind.TEXT_EXCERPT) return LibraryPreviewOutcome.TypeTile
            val bytes = readLocalBytes(item.localUri) ?: return LibraryPreviewOutcome.TypeTile
            val excerpt = LibraryPreviewPolicy.excerptFromText(bytes.toString(Charsets.UTF_8)) ?: return LibraryPreviewOutcome.TypeTile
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

        private fun previewUriFor(itemId: String): String {
            val targetFile = File(File(context.filesDir, LIBRARY_PREVIEWS_DIR), "library_preview_$itemId.png")
            return "file://${targetFile.absolutePath}"
        }

        private suspend fun renderDocumentJsonPreview(documentJson: String): ByteArray? =
            withContext(Dispatchers.IO) {
                val pdfBytes = generatePdf(documentJson)
                pdfPageRenderer(pdfBytes)
            }

        private companion object {
            const val TAG: String = "LibraryPreviewAdapter"
        }
    }
