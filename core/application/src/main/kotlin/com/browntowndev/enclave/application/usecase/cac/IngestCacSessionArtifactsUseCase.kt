package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacArtifactPort
import com.browntowndev.enclave.application.port.repository.LibraryFileStorePort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase
import com.browntowndev.enclave.application.usecase.library.LibraryIngestRequest
import com.browntowndev.enclave.domain.model.cac.CacArtifactInfo
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifest
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifestPolicy
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.library.LibraryItemTitlePolicy
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/** Outcome of one CAC artifact pull: kept item ids, acked daemon ids, failures. */
data class CacArtifactIngestResult(
    val ingestedItemIds: List<String> = emptyList(),
    val ackedArtifactIds: List<String> = emptyList(),
    val failedArtifactIds: List<String> = emptyList(),
) {
    val isFullyDrained: Boolean get() = failedArtifactIds.isEmpty()
}

/**
 * The one CAC file-return path (ENC-1091): gateway list → download →
 * encrypted local store → [IngestLibraryItemUseCase] → ack (201). The
 * exact-root `outbox-manifest.json` is metadata, never a kept item;
 * `*.preview.pdf` sidecars pair with their Office main file and are acked
 * with it, never kept standalone. Custody: an artifact is acked only
 * after its bytes are stored and its item ingested, so an interrupted
 * pull resumes by re-listing (ingest dedupes on session + content hash).
 * A locked vault fails every store, acking nothing; the caller retries
 * after unlock.
 */
class IngestCacSessionArtifactsUseCase
    @Inject
    constructor(
        private val cacArtifactPort: CacArtifactPort,
        private val ingestLibraryItem: IngestLibraryItemUseCase,
        private val fileStore: LibraryFileStorePort,
        private val messagePort: MessagePort,
    ) {
        suspend operator fun invoke(
            sessionId: String,
            chatId: String? = null,
        ): CacArtifactIngestResult {
            val artifacts = cacArtifactPort.listArtifacts(sessionId)
            if (artifacts.isEmpty()) return CacArtifactIngestResult()
            val manifest = loadManifest(sessionId, artifacts)
            val originMessageId = chatId?.let { resolveOriginMessageId(it) }
            val sidecarsByMain = artifacts.filter { isSidecar(it) }.associateBy { mainFilename(it.filename) }
            val ingested = mutableListOf<String>()
            val acked = mutableListOf<String>()
            val failed = mutableListOf<String>()
            for (artifact in artifacts) {
                if (artifact.filename == CacOutboxManifestPolicy.MANIFEST_FILENAME || isSidecar(artifact)) continue
                val outcome =
                    ingestOne(
                        context =
                            OneIngestContext(
                                sessionId = sessionId,
                                chatId = chatId,
                                originMessageId = originMessageId,
                            ),
                        artifact = artifact,
                        manifestEntry = manifest?.itemFor(artifact.filename),
                        sidecar = sidecarsByMain[artifact.filename],
                    )
                when (outcome) {
                    is OneOutcome.Kept -> {
                        ingested += outcome.itemId
                        acked += outcome.ackedIds
                    }
                    OneOutcome.Failed -> failed += artifact.artifactId
                }
            }
            if (manifest != null) {
                val manifestArtifact =
                    artifacts.first { it.filename == CacOutboxManifestPolicy.MANIFEST_FILENAME }
                if (cacArtifactPort.ackArtifact(sessionId, manifestArtifact.artifactId)) {
                    acked += manifestArtifact.artifactId
                }
            }
            return CacArtifactIngestResult(ingested, acked, failed)
        }

        private sealed interface OneOutcome {
            data class Kept(
                val itemId: String,
                val ackedIds: List<String>,
            ) : OneOutcome

            data object Failed : OneOutcome
        }

        private data class OneIngestContext(
            val sessionId: String,
            val chatId: String?,
            val originMessageId: MessageId?,
        )

        private suspend fun ingestOne(
            context: OneIngestContext,
            artifact: CacArtifactInfo,
            manifestEntry: com.browntowndev.enclave.domain.model.cac.CacOutboxManifestItem?,
            sidecar: CacArtifactInfo?,
        ): OneOutcome {
            val sessionId = context.sessionId
            val chatId = context.chatId
            val originMessageId = context.originMessageId
            val ackedIds = mutableListOf<String>()
            try {
                val download = cacArtifactPort.downloadArtifact(sessionId, artifact.artifactId)
                val sidecarBytes = sidecar?.let { cacArtifactPort.downloadArtifact(sessionId, it.artifactId).bytes }
                val localUri = fileStore.storeEncrypted(download.bytes, artifact.filename)
                val mimeType = effectiveMimeType(artifact, download.mimeType)
                val item =
                    ingestLibraryItem(
                        LibraryIngestRequest(
                            id = manifestEntry?.replacesItemId,
                            title =
                                LibraryItemTitlePolicy.titleFor(download.bytes, mimeType, artifact.filename)
                                    ?: artifact.filename,
                            mimeType = mimeType,
                            segment = segmentFor(mimeType),
                            provenance =
                                LibraryProvenance(
                                    sourceKind = LibrarySourceKind.CAC,
                                    chatId = chatId?.let { ChatId(it) },
                                    messageId = originMessageId,
                                    sessionId = sessionId,
                                ),
                            localUri = localUri,
                            contentHash = artifact.sha256,
                            sizeBytes = artifact.sizeBytes,
                            schemaVersion = manifestEntry?.schemaVersion,
                            schemaHash = manifestEntry?.schemaHash,
                        ),
                        sidecarPreviewBytes = sidecarBytes,
                    ) ?: return OneOutcome.Failed
                if (cacArtifactPort.ackArtifact(sessionId, artifact.artifactId)) {
                    ackedIds += artifact.artifactId
                }
                if (sidecar != null && cacArtifactPort.ackArtifact(sessionId, sidecar.artifactId)) {
                    ackedIds += sidecar.artifactId
                }
                return OneOutcome.Kept(item.id, ackedIds)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                return OneOutcome.Failed
            }
        }

        private suspend fun loadManifest(
            sessionId: String,
            artifacts: List<CacArtifactInfo>,
        ): CacOutboxManifest? {
            val manifestArtifact =
                artifacts.firstOrNull { it.filename == CacOutboxManifestPolicy.MANIFEST_FILENAME } ?: return null
            val download = cacArtifactPort.downloadArtifact(sessionId, manifestArtifact.artifactId)
            // Acked last, in invoke, after the files it describes are kept:
            // acking early would lose replaces/schema metadata on a retry.
            return CacOutboxManifestPolicy.parse(download.bytes.toString(Charsets.UTF_8))
        }

        private suspend fun resolveOriginMessageId(chatId: String): MessageId? {
            val messages = messagePort.getMessagesForChat(ChatId(chatId))
            return messages.lastOrNull { it.role == Role.ASSISTANT && it.messageState.isTerminal }?.id
        }

        private fun isSidecar(artifact: CacArtifactInfo): Boolean = artifact.filename.endsWith(SIDECAR_SUFFIX)

        private fun mainFilename(sidecarFilename: String): String = sidecarFilename.removeSuffix(SIDECAR_SUFFIX)

        private fun effectiveMimeType(
            artifact: CacArtifactInfo,
            downloadMimeType: String,
        ): String =
            listOf(artifact.mimeType, downloadMimeType).firstOrNull { it.isNotBlank() && it != OCTET_STREAM }
                ?: OCTET_STREAM

        private fun segmentFor(mimeType: String): LibrarySegment =
            if (mimeType.startsWith("image/") || mimeType.startsWith("video/")) {
                LibrarySegment.MEDIA
            } else {
                LibrarySegment.DOCUMENTS
            }

        private companion object {
            const val SIDECAR_SUFFIX: String = ".preview.pdf"
            const val OCTET_STREAM: String = "application/octet-stream"
        }
    }
