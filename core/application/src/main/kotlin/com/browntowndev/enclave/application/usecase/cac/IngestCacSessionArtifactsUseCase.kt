package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacArtifactPort
import com.browntowndev.enclave.application.port.repository.LibraryFileStorePort
import com.browntowndev.enclave.application.port.repository.LibraryItemTitlePort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase
import com.browntowndev.enclave.application.usecase.library.LibraryIngestOutcome
import com.browntowndev.enclave.application.usecase.library.LibraryIngestRequest
import com.browntowndev.enclave.domain.model.cac.CacArtifactDownload
import com.browntowndev.enclave.domain.model.cac.CacArtifactInfo
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifest
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifestContract
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifestItem
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.library.LibraryDocumentFormat
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest
import javax.inject.Inject

/** Outcome of one CAC artifact pull: kept item ids, acked daemon ids, failures. */
data class CacArtifactIngestResult(
    val ingestedItemIds: List<String> = emptyList(),
    val ackedArtifactIds: List<String> = emptyList(),
    val failedArtifactIds: List<String> = emptyList(),
    /**
     * Artifacts the publish gate refused (ENC-1096): consumed and acked so
     * the session drains, but never published; the live item keeps its
     * previous content and saved state. Kept apart from failures because
     * a retry would refuse them again.
     */
    val gateFailedArtifactIds: List<String> = emptyList(),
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
 * from LibraryItems grouped under their message. A publish-gate refusal
 * (ENC-1096) consumes the artifact (acked, staged file discarded) without
 * publishing it, and surfaces in [CacArtifactIngestResult.gateFailedArtifactIds];
 * no chat notice exists yet for refused edits, so the typed result is the
 * only signal until a notice pattern lands.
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
        suspend operator fun invoke(
            sessionId: String,
            chatId: String? = null,
            originMessageId: MessageId? = null,
        ): CacArtifactIngestResult {
            val artifacts = cacArtifactPort.listArtifacts(sessionId)
            if (artifacts.isEmpty()) return CacArtifactIngestResult()
            val manifestArtifact = artifacts.firstOrNull { it.filename == MANIFEST_FILENAME }
            val manifest = manifestArtifact?.let { cacArtifactPort.fetchOutboxManifest(sessionId, it.artifactId) }
            val origin = originMessageId ?: chatId?.let { resolveOriginMessageId(it) }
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
            val gateFailed = mutableListOf<String>()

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

            /** Gate-refused (ENC-1096): consumed like a failure, drained not retried. */
            data class GateRefused(
                val artifactId: String,
                val sidecarId: String? = null,
                val ackedIds: List<String> = emptyList(),
                val failedIds: List<String> = emptyList(),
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
                        ledger.gateFailed += artifactId
                        sidecarId?.let { ledger.gateFailed += it }
                        ledger.acked += ackedIds
                        ledger.failed += failedIds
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
                        id = entry?.replacesItemId,
                        replacesItemId = entry?.replacesItemId,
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
                        htmlText = htmlTextOrNull(download.bytes, mimeType),
                        stateMigrations = entry?.migrations,
                    ),
                    sidecarPreviewBytes = candidate.sidecarBytes,
                )
            return when (outcome) {
                is LibraryIngestOutcome.GateFailed -> {
                    // ENC-1096: discard the staged file, consume but never publish.
                    fileStore.discard(candidate.localUri)
                    ackConsumed(work, acks)
                    OneOutcome.GateRefused(artifact.artifactId, work.sidecar?.artifactId, acks.acked, acks.failed)
                }
                is LibraryIngestOutcome.Skipped -> OneOutcome.Failed(artifact.artifactId, work.sidecar?.artifactId)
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
        ): String? =
            if (LibraryMimeResolver.documentFormatFor(mimeType, isInteractiveHtml = false) == LibraryDocumentFormat.HTML) {
                String(bytes, Charsets.UTF_8)
            } else {
                null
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

        private suspend fun resolveOriginMessageId(chatId: String): MessageId? {
            val assistants = messagePort.getMessagesForChat(ChatId(chatId)).filter { it.role == Role.ASSISTANT }
            return (assistants.lastOrNull { it.messageState.isTerminal } ?: assistants.lastOrNull())?.id
        }

        private companion object {
            const val MANIFEST_FILENAME: String = CacOutboxManifestContract.MANIFEST_FILENAME
        }
    }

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
    listOf(artifact.mimeType, downloadMimeType).firstOrNull { it.isNotBlank() && it != OCTET_STREAM }
        ?: OCTET_STREAM

private const val SIDECAR_SUFFIX: String = ".preview.pdf"
private const val OCTET_STREAM: String = "application/octet-stream"
