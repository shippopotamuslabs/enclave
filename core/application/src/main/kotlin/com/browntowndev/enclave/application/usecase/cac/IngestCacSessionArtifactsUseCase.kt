package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacArtifactPort
import com.browntowndev.enclave.application.port.repository.LibraryFileStorePort
import com.browntowndev.enclave.application.port.repository.LibraryItemTitlePort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.services.cac.resolveCacOriginMessageId
import com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase
import com.browntowndev.enclave.application.usecase.library.LibraryIngestOutcome
import com.browntowndev.enclave.application.usecase.library.LibraryIngestRequest
import com.browntowndev.enclave.domain.model.cac.CacArtifactDownload
import com.browntowndev.enclave.domain.model.cac.CacArtifactInfo
import com.browntowndev.enclave.domain.model.cac.PublishGateFailure
import com.browntowndev.enclave.domain.model.cac.isTransientRefusal
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifest
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifestContract
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifestItem
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.library.LibraryDocumentFormat
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.security.MessageDigest
import javax.inject.Inject

/** One publish-gate refusal (ENC-1096) with everything a caller needs to report it. */
data class CacGateRefusal(
    val artifactId: String,
    val filename: String,
    val existingItemId: String?,
    val reasons: List<PublishGateFailure>,
)

/** Outcome of one CAC artifact pull: kept item ids, acked daemon ids, failures. */
data class CacArtifactIngestResult(
    val ingestedItemIds: List<String> = emptyList(),
    val ackedArtifactIds: List<String> = emptyList(),
    val failedArtifactIds: List<String> = emptyList(),
    /**
     * Artifacts the publish gate refused (ENC-1096), never published; the
     * live item keeps its previous content and saved state. Deterministic
     * refusals are consumed (acked) so the session drains. Transient
     * refusals (load timeout/error, rejected state write) stay unacked
     * and also appear in [failedArtifactIds] so the pull retries.
     */
    val gateFailed: List<CacGateRefusal> = emptyList(),
) {
    val isFullyDrained: Boolean get() = failedArtifactIds.isEmpty()
}

/**
 * The one CAC file-return path (ENC-1091): gateway list → download →
 * verify → encrypted local store → [IngestLibraryItemUseCase] → ack (201).
 * The exact-root `outbox-manifest.json` is metadata, never a kept item,
 * and is acked last only when every file drained, so a retry never loses
 * replaces/schema metadata. `*.preview.pdf` sidecars pair with their
 * Office main file. Custody: an artifact is acked only after its bytes
 * verify, store, and ingest; anything else stays listed and retries.
 * Chat anchoring is by provenance message: the read model builds cards
 * from LibraryItems grouped under their message. A deterministic
 * publish-gate refusal (ENC-1096) consumes the artifact (acked, staged
 * file discarded unless it is the live file) without publishing it,
 * posts a chat notice on the origin chat, and surfaces typed reasons
 * in [CacArtifactIngestResult.gateFailed]. A transient refusal stays
 * unacked for retry and posts no notice.
 */
class IngestCacSessionArtifactsUseCase
    @Inject
    constructor(
        private val cacArtifactPort: CacArtifactPort,
        private val ingestLibraryItem: IngestLibraryItemUseCase,
        private val fileStore: LibraryFileStorePort,
        private val titlePort: LibraryItemTitlePort,
        private val messagePort: MessagePort,
    ) {
        private val refusalNotifier = CacRefusalNotifier(messagePort)

        /**
         * Serialized per session across every caller (ENC-1357): the
         * inline turn-end pull and the WorkManager backstop worker run
         * through separate use-case instances (Hilt does not scope this
         * class), so the lock registry is shared companion state. Two
         * concurrent ingests of one session would double-ack a refused
         * artifact and double-post its chat notice; different sessions
         * still ingest in parallel.
         */
        suspend operator fun invoke(
            sessionId: String,
            chatId: String? = null,
            originMessageId: MessageId? = null,
        ): CacArtifactIngestResult =
            SESSION_INGEST_LOCKS.withLock(sessionId) {
                ingestSessionArtifacts(sessionId, chatId, originMessageId)
            }

        private suspend fun ingestSessionArtifacts(
            sessionId: String,
            chatId: String? = null,
            originMessageId: MessageId? = null,
        ): CacArtifactIngestResult {
            val artifacts = cacArtifactPort.listArtifacts(sessionId)
            if (artifacts.isEmpty()) return CacArtifactIngestResult()
            val manifestArtifact = artifacts.firstOrNull { it.filename == MANIFEST_FILENAME }
            val manifest = manifestArtifact?.let { cacArtifactPort.fetchOutboxManifest(sessionId, it.artifactId) }
            val origin =
                chatId?.let {
                    resolveCacOriginMessageId(
                        messagePort,
                        it,
                        originMessageId,
                        preferTerminalAssistant = true,
                    )
                }
            val ledger = IngestLedger()
            if (manifestArtifact != null && manifest == null) ledger.failed += manifestArtifact.artifactId
            drainOrphanSidecars(sessionId, artifacts, ledger)
            ingestListedArtifacts(
                artifacts
                    .filter { it.filename != MANIFEST_FILENAME && !isSidecar(it) }
                    .map { artifact ->
                        ArtifactWork(
                            sessionId = sessionId,
                            chatId = chatId,
                            originMessageId = origin,
                            artifact = artifact,
                            manifestEntry = manifest?.itemFor(artifact.filename),
                            sidecar = sidecarsByMain(artifacts)[artifact.filename],
                        )
                    },
                ledger,
            )
            if (manifest != null && manifestArtifact != null && ledger.failed.isEmpty()) {
                if (cacArtifactPort.ackArtifact(sessionId, manifestArtifact.artifactId)) {
                    ledger.acked += manifestArtifact.artifactId
                } else {
                    ledger.failed += manifestArtifact.artifactId
                }
            }
            return ledger.toResult()
        }

        private fun sidecarsByMain(artifacts: List<CacArtifactInfo>): Map<String, CacArtifactInfo> =
            artifacts.filter { isSidecar(it) }.associateBy { mainFilename(it.filename) }

        private suspend fun ingestListedArtifacts(
            works: List<ArtifactWork>,
            ledger: IngestLedger,
        ) {
            for (work in works) {
                ingestOne(work).fold(ledger)
            }
        }

        private class IngestLedger {
            val ingested = mutableListOf<String>()
            val acked = mutableListOf<String>()
            val failed = mutableListOf<String>()
            val gateFailed = mutableListOf<CacGateRefusal>()

            fun toResult(): CacArtifactIngestResult =
                CacArtifactIngestResult(ingested, acked, failed, gateFailed)
        }

        private sealed interface OneOutcome {
            data class Kept(
                val itemId: String,
                val ackedIds: List<String>,
                val failedIds: List<String> = emptyList(),
            ) : OneOutcome

            data class Failed(
                val artifactId: String,
                val sidecarId: String? = null,
            ) : OneOutcome

            /** Gate-refused (ENC-1096); [consumed] false means transient: unacked, retries. */
            data class GateRefused(
                val refusal: CacGateRefusal,
                val sidecarId: String? = null,
                val ackedIds: List<String> = emptyList(),
                val failedIds: List<String> = emptyList(),
                val consumed: Boolean = true,
            ) : OneOutcome

            fun fold(ledger: IngestLedger) {
                when (this) {
                    is Kept -> {
                        ledger.ingested += itemId
                        ledger.acked += ackedIds
                        ledger.failed += failedIds
                    }
                    is Failed -> {
                        ledger.failed += artifactId
                        sidecarId?.let { ledger.failed += it }
                    }
                    is GateRefused -> {
                        ledger.gateFailed += refusal
                        ledger.acked += ackedIds
                        ledger.failed += failedIds
                        if (!consumed) {
                            ledger.failed += refusal.artifactId
                            sidecarId?.let { ledger.failed += it }
                        }
                    }
                }
            }
        }

        private data class ArtifactWork(
            val sessionId: String,
            val chatId: String?,
            val originMessageId: MessageId?,
            val artifact: CacArtifactInfo,
            val manifestEntry: CacOutboxManifestItem?,
            val sidecar: CacArtifactInfo?,
        )

        private suspend fun ingestOne(work: ArtifactWork): OneOutcome {
            val sessionId = work.sessionId
            val chatId = work.chatId
            val originMessageId = work.originMessageId
            val artifact = work.artifact
            val acks = AckLedger()
            try {
                val download = cacArtifactPort.downloadArtifact(sessionId, artifact.artifactId)
                if (!bytesMatchListing(artifact, download.bytes)) {
                    return OneOutcome.Failed(artifact.artifactId, work.sidecar?.artifactId)
                }
                val sidecarBytes = work.sidecar?.let { cacArtifactPort.downloadArtifact(sessionId, it.artifactId).bytes }
                val localUri = fileStore.storeEncrypted(download.bytes, storeFileName(artifact))
                val mimeType = effectiveMimeType(artifact, download.mimeType)
                return publishCandidate(work, CandidateDownload(download, sidecarBytes, localUri, mimeType), acks)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                return OneOutcome.Failed(artifact.artifactId, work.sidecar?.artifactId)
            }
        }

        private suspend fun publishCandidate(
            work: ArtifactWork,
            candidate: CandidateDownload,
            acks: AckLedger,
        ): OneOutcome {
            val sessionId = work.sessionId
            val artifact = work.artifact
            val entry = work.manifestEntry
            val download = candidate.download
            val mimeType = candidate.mimeType
            val outcome =
                ingestLibraryItem.invokeWithOutcome(
                    LibraryIngestRequest(
                        // Path identity (ENC-1357): without a manifest
                        // replaces_item_id, the entry id is derived
                        // deterministically from (sessionId, outbox-relative
                        // path) so a later delivery at the same path
                        // overwrites the same Library entry in place. A
                        // replaces_item_id (living DOCUMENTS) still wins.
                        id = entry?.replacesItemId ?: cacPathItemId(sessionId, artifact.filename),
                        replacesItemId = entry?.replacesItemId,
                        pathOverwrite = entry?.replacesItemId == null,
                        title = titlePort.titleFor(download.bytes, mimeType, artifact.filename) ?: artifact.filename,
                        mimeType = mimeType,
                        segment = LibraryMimeResolver.segmentForMimeType(mimeType),
                        provenance =
                            LibraryProvenance(
                                sourceKind = LibrarySourceKind.CAC,
                                chatId = work.chatId?.let { ChatId(it) },
                                messageId = work.originMessageId,
                                sessionId = sessionId,
                            ),
                        localUri = candidate.localUri,
                        contentHash = artifact.sha256,
                        sizeBytes = artifact.sizeBytes,
                        schemaVersion = entry?.schemaVersion,
                        schemaHash = entry?.schemaHash,
                        htmlText = htmlTextOrNull(download.bytes, mimeType, artifact.filename),
                        stateMigrations = entry?.migrations,
                    ),
                    sidecarPreviewBytes = candidate.sidecarBytes,
                )
            return when (outcome) {
                is LibraryIngestOutcome.GateFailed -> gateRefusedOutcome(work, candidate, outcome, acks)
                is LibraryIngestOutcome.Skipped -> {
                    fileStore.discard(candidate.localUri)
                    OneOutcome.Failed(artifact.artifactId, work.sidecar?.artifactId)
                }
                is LibraryIngestOutcome.Kept -> {
                    ackConsumed(work, acks)
                    OneOutcome.Kept(outcome.item.id, acks.acked, acks.failed)
                }
            }
        }

        private data class CandidateDownload(
            val download: CacArtifactDownload,
            val sidecarBytes: ByteArray?,
            val localUri: String,
            val mimeType: String,
        )

        private class AckLedger {
            val acked = mutableListOf<String>()
            val failed = mutableListOf<String>()
        }

        /** Acks sidecar then main (ENC-1096): stranded-sidecar safe order. */
        private suspend fun ackConsumed(
            work: ArtifactWork,
            acks: AckLedger,
        ) {
            val sessionId = work.sessionId
            work.sidecar?.let { sidecar ->
                if (cacArtifactPort.ackArtifact(sessionId, sidecar.artifactId)) {
                    acks.acked += sidecar.artifactId
                } else {
                    acks.failed += sidecar.artifactId
                }
            }
            if (cacArtifactPort.ackArtifact(sessionId, work.artifact.artifactId)) {
                acks.acked += work.artifact.artifactId
            } else {
                acks.failed += work.artifact.artifactId
            }
        }

        private fun htmlTextOrNull(
            bytes: ByteArray,
            mimeType: String,
            filename: String,
        ): String? {
            val byMime =
                LibraryMimeResolver.documentFormatFor(mimeType, isInteractiveHtml = false) ==
                    LibraryDocumentFormat.HTML
            val byName = filename.lowercase().endsWith(".html") || filename.lowercase().endsWith(".htm")
            return if (byMime || byName) String(bytes, Charsets.UTF_8) else null
        }

        /**
         * Gate-refusal handling (ENC-1096, S1/S2/S12): transient reasons
         * stay unacked with the staged file kept for the retry pull;
         * deterministic reasons consume the artifact, discard the staged
         * file (unless it is still the live file), and post a chat notice.
         */
        private suspend fun gateRefusedOutcome(
            work: ArtifactWork,
            candidate: CandidateDownload,
            outcome: LibraryIngestOutcome.GateFailed,
            acks: AckLedger,
        ): OneOutcome {
            val artifact = work.artifact
            val refusal =
                CacGateRefusal(
                    artifactId = artifact.artifactId,
                    filename = artifact.filename,
                    existingItemId = outcome.existingItemId,
                    reasons = outcome.reasons,
                )
            if (outcome.reasons.isTransientRefusal()) {
                return OneOutcome.GateRefused(refusal, work.sidecar?.artifactId, consumed = false)
            }
            if (outcome.existingLocalUri != candidate.localUri) {
                fileStore.discard(candidate.localUri)
            }
            ackConsumed(work, acks)
            refusalNotifier.post(work.chatId, refusal)
            return OneOutcome.GateRefused(
                refusal,
                work.sidecar?.artifactId,
                acks.acked,
                acks.failed,
                consumed = true,
            )
        }

        /**
         * A sidecar whose main file is absent from the listing can never be
         * paired; download and ack it so the session can drain instead of
         * retrying forever. Failures count as failed for this pull.
         */
        private suspend fun drainOrphanSidecars(
            sessionId: String,
            artifacts: List<CacArtifactInfo>,
            ledger: IngestLedger,
        ) {
            val mainFilenames = artifacts.filter { !isSidecar(it) }.map { it.filename }.toSet()
            for (sidecar in artifacts.filter { isSidecar(it) && mainFilename(it.filename) !in mainFilenames }) {
                try {
                    cacArtifactPort.downloadArtifact(sessionId, sidecar.artifactId)
                    if (cacArtifactPort.ackArtifact(sessionId, sidecar.artifactId)) {
                        ledger.acked += sidecar.artifactId
                    } else {
                        ledger.failed += sidecar.artifactId
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    ledger.failed += sidecar.artifactId
                }
            }
        }


        private companion object {
            const val MANIFEST_FILENAME: String = CacOutboxManifestContract.MANIFEST_FILENAME

            val SESSION_INGEST_LOCKS: SessionMutexRegistry = SessionMutexRegistry()
        }
    }

/**
 * Deterministic LibraryItem id for one CAC outbox path (ENC-1357):
 * `UUID.nameUUIDFromBytes` (MD5-based, name-version UUID) over
 * `"<sessionId>\n<filename>"` in UTF-8, where [filename] is the
 * daemon's outbox-relative path verbatim (nested paths preserved, no
 * `outbox/` prefix). Same session + same path always derives the same
 * id, so re-delivery finds the prior entry by id and overwrites it in
 * place; a different path or a different session derives a different id.
 */
private fun cacPathItemId(
    sessionId: String,
    filename: String,
): String = UUID.nameUUIDFromBytes("$sessionId\n$filename".toByteArray(Charsets.UTF_8)).toString()

private fun isSidecar(artifact: CacArtifactInfo): Boolean = artifact.filename.endsWith(SIDECAR_SUFFIX)

private fun mainFilename(sidecarFilename: String): String = sidecarFilename.removeSuffix(SIDECAR_SUFFIX)

private fun bytesMatchListing(
    artifact: CacArtifactInfo,
    bytes: ByteArray,
): Boolean {
    if (artifact.sizeBytes > 0 && bytes.size.toLong() != artifact.sizeBytes) return false
    if (artifact.sha256.isBlank()) return true
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    val hex = digest.joinToString("") { "%02x".format(it) }
    return hex.equals(artifact.sha256, ignoreCase = true)
}

private fun storeFileName(artifact: CacArtifactInfo): String {
    val prefix = artifact.sha256.take(16).ifBlank { "nosha" }
    return "${prefix}_${artifact.filename}"
}

private fun effectiveMimeType(
    artifact: CacArtifactInfo,
    downloadMimeType: String,
): String =
    listOf(artifact.mimeType, downloadMimeType)
        .map { it.substringBefore(';').trim() }
        .firstOrNull { it.isNotBlank() && it != OCTET_STREAM } ?: OCTET_STREAM

/**
 * Keyed per-session mutexes with refcount cleanup (ENC-1357): an entry
 * exists only while a session ingest holds or waits on its lock, so the
 * map stays bounded by in-flight sessions and never grows per session seen.
 */
private class SessionMutexRegistry {
    private val guard = Any()
    private val mutexes = mutableMapOf<String, Entry>()

    private class Entry(
        val mutex: Mutex = Mutex(),
        var refs: Int = 0,
    )

    suspend fun <T> withLock(
        sessionId: String,
        block: suspend () -> T,
    ): T {
        val entry =
            synchronized(guard) {
                mutexes.getOrPut(sessionId) { Entry() }.also { it.refs += 1 }
            }
        try {
            return entry.mutex.withLock { block() }
        } finally {
            synchronized(guard) {
                entry.refs -= 1
                if (entry.refs == 0 && !entry.mutex.isLocked && mutexes[sessionId] === entry) {
                    mutexes.remove(sessionId)
                }
            }
        }
    }
}

private const val SIDECAR_SUFFIX: String = ".preview.pdf"
private const val OCTET_STREAM: String = "application/octet-stream"

/**
 * Best-effort chat notice for a deterministic gate refusal (ENC-1096):
 * the refusal stands in the typed result even when this write fails.
 */
private class CacRefusalNotifier(
    private val messagePort: MessagePort,
) {
    suspend fun post(
        workChatId: String?,
        refusal: CacGateRefusal,
    ) {
        val chatId = workChatId ?: return
        try {
            messagePort.saveMessage(
                Message(
                    id = MessageId(UUID.randomUUID().toString()),
                    chatId = ChatId(chatId),
                    content = Content(text = noticeText(refusal)),
                    role = Role.ASSISTANT,
                    messageState = MessageState.COMPLETE,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort notice; the typed refusal stands on its own.
        }
    }

    private fun noticeText(refusal: CacGateRefusal): String {
        val reasonText =
            refusal.reasons.joinToString("; ") { failure ->
                val where = failure.key?.let { " ($it)" }.orEmpty()
                val detail = failure.detail.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
                "${failure.reason.name}$where$detail"
            }
        return "Enclave refused a document update from the coding session and kept " +
            "the previous version of ${refusal.filename}.\nReasons: $reasonText\n" +
            "Fix the document or its manifest migrations in the session, or edit the " +
            "existing document again to retry."
    }
}
