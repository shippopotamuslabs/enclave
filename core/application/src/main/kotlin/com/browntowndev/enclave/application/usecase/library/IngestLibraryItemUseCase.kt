package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.repository.LibraryStateWriteRejectedException
import com.browntowndev.enclave.application.port.repository.LibraryItemStatePort
import com.browntowndev.enclave.application.port.repository.LivingPublishGateOutcome
import com.browntowndev.enclave.application.port.repository.LivingPublishGatePort
import com.browntowndev.enclave.application.port.repository.LivingPublishGateRequest
import com.browntowndev.enclave.domain.model.cac.CacStateMigrations
import com.browntowndev.enclave.domain.model.cac.CacStateSchemaExtraction
import com.browntowndev.enclave.domain.model.cac.CacStateSchemaExtractor
import com.browntowndev.enclave.domain.model.cac.LivingPublishPlan
import com.browntowndev.enclave.domain.model.cac.PublishGateFailure
import com.browntowndev.enclave.domain.model.cac.PublishGateFailureReason
import com.browntowndev.enclave.domain.model.library.LibraryDocumentFormat
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryItemState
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
    /**
     * Staged HTML text for the publish gate (ENC-1096). Set by the CAC path
     * from the downloaded bytes; null skips the gate (docgen JSON path).
     */
    val htmlText: String? = null,
    /** Declarative state migrations from the manifest (ENC-1096, CAC-100 order). */
    val stateMigrations: CacStateMigrations? = null,
    /**
     * CAC outbox-relative path delivery (ENC-1357): identity is the
     * caller's deterministic (session, path) [id], so session+hash dedupe
     * is skipped (a different path with identical bytes stays a separate
     * entry, and an ack retry still finds the entry by id). An opaque
     * delivery (no schema version/hash in this request, no gate plan)
     * clears the prior entry's stale schema version/hash for the new
     * bytes — but never for a living item that carries a state schema,
     * whose linkage (and saved state) the gate owns.
     */
    val pathOverwrite: Boolean = false,
)

/** Typed ingest result (ENC-1096): kept item, gate refusal, or blank skip. */
sealed interface LibraryIngestOutcome {
    data class Kept(
        val item: LibraryItem,
    ) : LibraryIngestOutcome

    /** Gate refused the staged candidate; the live item and state are untouched. */
    data class GateFailed(
        val existingItemId: String?,
        val reasons: List<PublishGateFailure>,
        val existingLocalUri: String? = null,
    ) : LibraryIngestOutcome

    /** Blank docgen document: nothing written; [existing] is the untouched row. */
    data class Skipped(
        val existing: LibraryItem?,
    ) : LibraryIngestOutcome
}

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
        private val publishGatePort: LivingPublishGatePort,
        private val statePort: LibraryItemStatePort,
    ) {
        private val gateRunner = LivingPublishGateRunner(publishGatePort, statePort)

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
            // S17: staged HTML must use the outcome API; this operator maps
            // a gate refusal to null and would lose the reasons silently.
            require(request.htmlText == null) {
                "Staged HTML ingest must use invokeWithOutcome so gate refusals stay typed"
            }
            return when (val outcome = invokeWithOutcome(request, sidecarPreviewBytes)) {
                is LibraryIngestOutcome.Kept -> outcome.item
                is LibraryIngestOutcome.GateFailed -> null
                is LibraryIngestOutcome.Skipped -> outcome.existing
            }
        }

        /**
         * Typed-outcome ingest (ENC-1096): a living candidate first passes
         * the publish gate against the saved state; only then does the
         * merge/swap publish content, migrated state, and schema together.
         * A gate failure writes nothing: the live row, file, and saved
         * state stay byte-identical.
         */
        suspend fun invokeWithOutcome(
            request: LibraryIngestRequest,
            sidecarPreviewBytes: ByteArray? = null,
        ): LibraryIngestOutcome {
            val existing = resolveExisting(request)
            if (isBlankDocgenDocument(request)) return LibraryIngestOutcome.Skipped(existing)
            val plan = when (val gate = gateRunner.evaluate(request, existing)) {
                is GateDecision.NotApplicable -> null
                is GateDecision.Passed -> gate.plan
                is GateDecision.Failed ->
                    return LibraryIngestOutcome.GateFailed(existing?.id, gate.reasons, existing?.localUri)
            }
            // Timestamp captured at publish time, after the gate: a user
            // edit saved during gate evaluation must win last-write-wins.
            val now = clock.currentTimeMillis()
            val merged = mergedItem(request, existing, now, plan)
            // One preview pass inside the port upsert: the sidecar twin
            // (when paired) renders there and replaces any stale asset.
            val migrated = plan?.migratedStateJson
            val item =
                try {
                    if (migrated != null) {
                        val state = LibraryItemState(itemId = merged.id, stateJson = migrated, updatedAtMillis = now)
                        libraryItemPort.upsertItem(merged, sidecarPreviewBytes, state)
                    } else {
                        libraryItemPort.upsertItem(merged, sidecarPreviewBytes)
                    }
                } catch (e: LibraryStateWriteRejectedException) {
                    return LibraryIngestOutcome.GateFailed(
                        existing?.id,
                        listOf(
                            PublishGateFailure(
                                PublishGateFailureReason.STATE_WRITE_REJECTED,
                                detail = e.message.orEmpty(),
                            ),
                        ),
                        existing?.localUri,
                    )
                }
            return LibraryIngestOutcome.Kept(item)
        }

        private fun mergedItem(
            request: LibraryIngestRequest,
            existing: LibraryItem?,
            now: Long,
            plan: LivingPublishPlan?,
        ): LibraryItem {
            val derivedStale = existing != null && contentChanged(request, existing)
            val schema = gateRunner.schemaLinkage(request, existing, plan)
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
                stateSchemaJson = schema.stateSchemaJson,
                schemaVersion = schema.schemaVersion,
                schemaHash = schema.schemaHash,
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
            // Path deliveries key identity on (session, path) by id alone
            // (ENC-1357): falling through to session+hash would merge a
            // different path that happens to carry identical bytes.
            if (request.pathOverwrite) return null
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

/** Gate verdict inside [LivingPublishGateRunner] (ENC-1096). */
private sealed interface GateDecision {
    data object NotApplicable : GateDecision

    data class Passed(
        val plan: LivingPublishPlan,
    ) : GateDecision

    data class Failed(
        val reasons: List<PublishGateFailure>,
    ) : GateDecision
}

/** Living schema values landing on the merged item (ENC-1096). */
private data class SchemaLinkage(
    val stateSchemaJson: String?,
    val schemaVersion: Int?,
    val schemaHash: String?,
)

/**
 * Gate evaluation and migrated-state write for [IngestLibraryItemUseCase]
 * (ENC-1096), split out to keep the use case cohesion-sized: decides
 * applicability and runs the gate port; the publish write itself
 * is the atomic port call in the use case.
 */
private class LivingPublishGateRunner(
    private val publishGatePort: LivingPublishGatePort,
    private val statePort: LibraryItemStatePort,
) {
    suspend fun evaluate(
        request: LibraryIngestRequest,
        existing: LibraryItem?,
    ): GateDecision {
        val savedState = existing?.let { statePort.getState(it.id)?.stateJson }
        // Living linkage = declared schema, or saved state on an HTML item.
        // A stray state row on a non-HTML docgen document keeps the ENC-1093
        // carry-over flow and does not engage the gate.
        val existingIsHtml =
            existing != null &&
                LibraryMimeResolver.documentFormatFor(existing.mimeType, existing.isInteractiveHtml) ==
                    LibraryDocumentFormat.HTML
        val existingCarries = existing?.stateSchemaJson != null || (savedState != null && existingIsHtml)
        val htmlText = request.htmlText
            ?: return if (existingCarries) {
                // S4: replacing a living document without staged HTML cannot
                // be validated; fail closed instead of swapping ungated.
                GateDecision.Failed(
                    listOf(
                        PublishGateFailure(
                            PublishGateFailureReason.SCHEMA_MISSING,
                            detail = "living document replaced without staged HTML for validation",
                        ),
                    ),
                )
            } else {
                GateDecision.NotApplicable
            }
        val extraction = CacStateSchemaExtractor.extract(htmlText)
        if (!isHtmlCandidate(request, existing, htmlText, extraction)) {
            return if (existingCarries) {
                GateDecision.Failed(
                    listOf(
                        PublishGateFailure(
                            PublishGateFailureReason.SCHEMA_MISSING,
                            detail = "living document replaced with non-HTML content",
                        ),
                    ),
                )
            } else {
                GateDecision.NotApplicable
            }
        }
        val outcome =
            publishGatePort.evaluate(
                LivingPublishGateRequest(
                    htmlText = htmlText,
                    savedStateJson = savedState,
                    migrations = request.stateMigrations,
                    existingCarriesStateOrSchema = existingCarries,
                    manifestSchemaVersion = request.schemaVersion,
                    manifestSchemaHash = request.schemaHash,
                ),
            )
        return when (outcome) {
            is LivingPublishGateOutcome.Passed -> GateDecision.Passed(outcome.plan)
            is LivingPublishGateOutcome.Failed -> GateDecision.Failed(outcome.reasons)
        }
    }

    private fun isHtmlCandidate(
        request: LibraryIngestRequest,
        existing: LibraryItem?,
        htmlText: String,
        extraction: CacStateSchemaExtraction,
    ): Boolean {
        val byMime =
            LibraryMimeResolver.documentFormatFor(request.mimeType, existing?.isInteractiveHtml == true) ==
                LibraryDocumentFormat.HTML
        // Sniff backstop (S8): charset-parameter or octet-stream MIME labels
        // must not publish living HTML ungated.
        return byMime || extraction !is CacStateSchemaExtraction.Absent || "CACBridge" in htmlText
    }

    fun schemaLinkage(
        request: LibraryIngestRequest,
        existing: LibraryItem?,
        plan: LivingPublishPlan?,
    ): SchemaLinkage {
        // Opaque path overwrite (ENC-1357): the new bytes declare no schema
        // version/hash, so the prior entry's values must not survive onto
        // them. A living item carrying a state schema keeps its linkage
        // untouched — the publish gate owns that transition (ENC-1096).
        val clearsStale =
            request.pathOverwrite &&
                plan?.schemaVersion == null &&
                plan?.schemaHash == null &&
                plan?.schemaJson == null &&
                request.schemaVersion == null &&
                request.schemaHash == null &&
                existing?.stateSchemaJson == null
        return SchemaLinkage(
            stateSchemaJson = plan?.schemaJson ?: existing?.stateSchemaJson,
            schemaVersion = if (clearsStale) null else plan?.schemaVersion ?: request.schemaVersion ?: existing?.schemaVersion,
            schemaHash = if (clearsStale) null else plan?.schemaHash ?: request.schemaHash ?: existing?.schemaHash,
        )
    }
}
