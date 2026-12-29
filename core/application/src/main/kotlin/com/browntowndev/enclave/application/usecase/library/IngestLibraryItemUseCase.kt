package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.domain.model.library.LibraryDocumentFormat
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.library.LibrarySyncState
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.util.Clock
import java.util.UUID
import javax.inject.Inject

/**
 * One kept-file ingest request (ENC-1090): a generator produces bytes and
 * metadata; ingest alone decides item creation. The port upsert stores the
 * item, produces its preview once, and triggers sync, so every generator
 * (docgen, Studio media, CAC in ENC-1091) lands through this one function.
 */
data class LibraryIngestRequest(
    val title: String,
    val mimeType: String,
    val segment: LibrarySegment,
    val provenance: LibraryProvenance,
    val id: String? = null,
    /**
     * The existing item this ingest replaces as a new version (ENC-1093):
     * resolution prefers it over [id] and session+hash, so the attached
     * item keeps its id, folder, pins, and living-document state.
     */
    val replacesItemId: String? = null,
    val localUri: String = "",
    val documentJson: String? = null,
    val targetFormat: MimeType? = null,
    val folderId: String? = null,
    val prompt: String? = null,
    val mediaType: String? = null,
    val author: String? = null,
    val sizeBytes: Long = 0L,
    val contentHash: String? = null,
    val createdAt: Long? = null,
    /** Metadata edits (Studio update) keep the stored sync state. */
    val preserveExistingSyncState: Boolean = false,
    /**
     * Explicit folder clear for metadata edits: a null [folderId] otherwise
     * means "keep the stored folder", so moving an item back to the default
     * album passes this flag instead of relying on null.
     */
    val clearFolder: Boolean = false,
    /** Living-document schema linkage from the CAC outbox manifest (ENC-1091). */
    val schemaVersion: Int? = null,
    val schemaHash: String? = null,
)

/**
 * Creates or replaces the kept Library item for [LibraryIngestRequest].
 * Re-ingest preserves user state (pins, remote URLs, living-document
 * schema linkage) and, on replace, the existing provenance kind and
 * session while taking chat/message from the request (ENC-1093).
 * Derived preview/excerpt carry over only when the content is unchanged;
 * a content change clears them so they regenerate (ENC-1093). A blank
 * docgen document never writes: the existing row (if any) stays
 * untouched, and null returns when nothing was ever kept under that
 * identity.
 */
class IngestLibraryItemUseCase
    @Inject
    constructor(
        private val libraryItemPort: LibraryItemPort,
        private val clock: Clock,
    ) {
        /**
         * [sidecarPreviewBytes] is an Office `*.preview.pdf` twin paired by
         * the caller (ENC-1091): after the port upsert stores the item, the
         * sidecar renders its page-1 preview when the plain upsert preview
         * produced no asset.
         */
        suspend operator fun invoke(
            request: LibraryIngestRequest,
            sidecarPreviewBytes: ByteArray? = null,
        ): LibraryItem? {
            val existing = resolveExisting(request)
            if (isBlankDocgenDocument(request)) return existing
            val now = clock.currentTimeMillis()
            // One preview pass inside the port upsert: the sidecar twin
            // (when paired) renders there and replaces any stale asset.
            return libraryItemPort.upsertItem(mergedItem(request, existing, now), sidecarPreviewBytes)
        }

        private fun mergedItem(
            request: LibraryIngestRequest,
            existing: LibraryItem?,
            now: Long,
        ): LibraryItem {
            val derivedStale = existing != null && contentChanged(request, existing)
            return LibraryItem(
                id = existing?.id ?: request.id ?: UUID.randomUUID().toString(),
                title = request.title,
                mimeType = request.mimeType,
                sizeBytes = request.sizeBytes.takeIf { it > 0L } ?: existing?.sizeBytes ?: 0L,
                contentHash = prefer(request.contentHash, existing?.contentHash),
                segment = request.segment,
                folderId = if (request.clearFolder) null else prefer(request.folderId, existing?.folderId),
                pinnedInLibrary = existing?.pinnedInLibrary ?: false,
                pinnedToHistory = existing?.pinnedToHistory ?: false,
                createdAt = prefer(existing?.createdAt, request.createdAt) ?: now,
                modifiedAt = now,
                lastOpenedAt = existing?.lastOpenedAt,
                provenance = mergedProvenance(request, existing),
                syncState = syncStateFor(request, existing),
                localUri = request.localUri.ifBlank { existing?.localUri.orEmpty() },
                previewUri = if (derivedStale) null else existing?.previewUri,
                remoteUrl = existing?.remoteUrl,
                remotePreviewUrl = existing?.remotePreviewUrl,
                isInteractiveHtml =
                    existing?.isInteractiveHtml == true &&
                        LibraryMimeResolver.documentFormatFor(request.mimeType, isInteractiveHtml = false) ==
                            LibraryDocumentFormat.HTML,
                prompt = prefer(request.prompt, existing?.prompt),
                mediaType = prefer(request.mediaType, existing?.mediaType),
                documentJson = prefer(request.documentJson, existing?.documentJson),
                author = prefer(request.author, existing?.author),
                targetFormat = prefer(request.targetFormat, existing?.targetFormat),
                extractedText = if (derivedStale) null else existing?.extractedText,
                stateSchemaJson = existing?.stateSchemaJson,
                schemaVersion = prefer(request.schemaVersion, existing?.schemaVersion),
                schemaHash = prefer(request.schemaHash, existing?.schemaHash),
            )
        }

        /**
         * Replace keeps the existing kind and session (a docgen replacement
         * of a CAC living document stays CAC with its schema/state linkage);
         * chat and message follow the request that produced the new version.
         */
        private fun mergedProvenance(
            request: LibraryIngestRequest,
            existing: LibraryItem?,
        ): LibraryProvenance =
            if (existing == null) {
                request.provenance
            } else {
                existing.provenance.copy(
                    chatId = request.provenance.chatId,
                    messageId = request.provenance.messageId,
                )
            }

        private fun contentChanged(
            request: LibraryIngestRequest,
            existing: LibraryItem,
        ): Boolean {
            val documentChanged = request.documentJson != null && request.documentJson != existing.documentJson
            val uriChanged = request.localUri.isNotBlank() && request.localUri != existing.localUri
            val hashChanged = request.contentHash != null && request.contentHash != existing.contentHash
            return documentChanged || uriChanged || hashChanged
        }

        private fun <T> prefer(
            primary: T?,
            fallback: T?,
        ): T? = primary ?: fallback

        private suspend fun resolveExisting(request: LibraryIngestRequest): LibraryItem? {
            val byReplaces = request.replacesItemId?.let { libraryItemPort.getItemById(it) }
            // ENC-1093: only a document can be replaced in place; a missing,
            // deleted, or media target falls through to id/session identity.
            if (byReplaces != null && byReplaces.segment == LibrarySegment.DOCUMENTS) return byReplaces
            val byId = request.id?.let { libraryItemPort.getItemById(it) }
            if (byId != null) return byId
            val sessionId = request.provenance.sessionId
            val contentHash = request.contentHash
            if (sessionId == null || contentHash == null) return null
            return libraryItemPort.findBySessionAndContentHash(sessionId, contentHash)
        }

        private fun isBlankDocgenDocument(request: LibraryIngestRequest): Boolean =
            request.provenance.sourceKind == LibrarySourceKind.DOCGEN && request.documentJson.isNullOrBlank()

        private fun syncStateFor(
            request: LibraryIngestRequest,
            existing: LibraryItem?,
        ): LibrarySyncState {
            if (request.preserveExistingSyncState) return existing?.syncState ?: initialSyncState(request)
            return initialSyncState(request)
        }

        private fun initialSyncState(request: LibraryIngestRequest): LibrarySyncState =
            if (request.provenance.sourceKind == LibrarySourceKind.DOCGEN) {
                LibrarySyncState.LOCAL_ONLY
            } else {
                LibrarySyncState.PENDING_UPLOAD
            }
    }
