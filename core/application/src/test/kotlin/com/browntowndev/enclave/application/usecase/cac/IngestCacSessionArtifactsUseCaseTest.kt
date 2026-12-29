package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.usecase.library.GenerateLibraryPreviewUseCase
import com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase
import com.browntowndev.enclave.core.testing.FakeCacArtifactPort
import com.browntowndev.enclave.core.testing.FakeLibraryFileStorePort
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.FakeLibraryPreviewPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.cac.CacArtifactDownload
import com.browntowndev.enclave.domain.model.cac.CacArtifactInfo
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class IngestCacSessionArtifactsUseCaseTest {
    private val artifactPort = FakeCacArtifactPort()
    private val itemPort = FakeLibraryItemPort()
    private val fileStore = FakeLibraryFileStorePort()
    private val previewPort = FakeLibraryPreviewPort()
    private val messagePort = FakeMessagePort()
    private val ingest =
        IngestLibraryItemUseCase(itemPort, TestClock(5_000L), GenerateLibraryPreviewUseCase(previewPort))
    private val useCase =
        IngestCacSessionArtifactsUseCase(artifactPort, ingest, fileStore, messagePort)

    @Test
    fun invoke_pdfAndHtmlLandWithPreviewProvenanceAndAck() =
        runTest {
            seedOriginMessage()
            artifactPort.seed(
                SESSION,
                info("art-pdf", "report.pdf", "application/pdf", "hash-pdf"),
                CacArtifactDownload("%PDF-1.7 /Title (Annual Report)".toByteArray(), "application/pdf"),
            )
            artifactPort.seed(
                SESSION,
                info("art-html", "page.html", "text/html", "hash-html"),
                CacArtifactDownload("<title>Landing Page</title>".toByteArray(), "text/html"),
            )

            val result = useCase(SESSION, CHAT)

            assertTrue(result.isFullyDrained)
            assertEquals(setOf("art-pdf", "art-html"), artifactPort.ackedArtifactIds.toSet())
            val items = itemPort.observeAllItems().first()
            assertEquals(2, items.size)
            val pdf = items.first { it.contentHash == "hash-pdf" }
            assertEquals("Annual Report", pdf.title)
            assertEquals(LibrarySegment.DOCUMENTS, pdf.segment)
            assertEquals(SESSION, pdf.provenance.sessionId)
            assertEquals(ChatId(CHAT), pdf.provenance.chatId)
            assertEquals(MessageId("msg-1"), pdf.provenance.messageId)
            val html = items.first { it.contentHash == "hash-html" }
            assertEquals("Landing Page", html.title)
        }

    @Test
    fun invoke_manifestPairsSidecarAndIsNotKept() =
        runTest {
            val manifest =
                """{"version":1,"items":[{"filename":"deck.docx","replaces_item_id":"deck-item","schema_version":1}]}"""
            artifactPort.seed(
                SESSION,
                info("art-manifest", "outbox-manifest.json", "application/json", "hash-manifest"),
                CacArtifactDownload(manifest.toByteArray(), "application/json"),
            )
            artifactPort.seed(
                SESSION,
                info("art-deck", "deck.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "hash-deck"),
                CacArtifactDownload("docx-bytes".toByteArray(), "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            )
            artifactPort.seed(
                SESSION,
                info("art-sidecar", "deck.docx.preview.pdf", "application/pdf", "hash-sidecar"),
                CacArtifactDownload("sidecar-pdf".toByteArray(), "application/pdf"),
            )
            previewPort.outcome =
                com.browntowndev.enclave.application.port.repository.LibraryPreviewOutcome.Asset("file:///previews/deck.png")

            val result = useCase(SESSION, CHAT)

            assertTrue(result.isFullyDrained)
            val items = itemPort.observeAllItems().first()
            assertEquals(1, items.size)
            assertEquals("deck-item", items.single().id)
            assertEquals(1, items.single().schemaVersion)
            assertEquals(setOf("art-deck", "art-sidecar", "art-manifest"), artifactPort.ackedArtifactIds.toSet())
            assertTrue(previewPort.requests.any { it.sidecarPreviewBytes?.contentEquals("sidecar-pdf".toByteArray()) == true })
        }

    @Test
    fun invoke_repeatPullDedupesBySessionAndHash() =
        runTest {
            artifactPort.seed(
                SESSION,
                info("art-1", "notes.txt", "text/plain", "hash-1"),
                CacArtifactDownload("hello".toByteArray(), "text/plain"),
            )

            useCase(SESSION, CHAT)
            val second = useCase(SESSION, CHAT)

            assertTrue(second.isFullyDrained)
            assertEquals(1, itemPort.observeAllItems().first().size)
        }

    @Test
    fun invoke_downloadFailureLeavesArtifactUnackedForResume() =
        runTest {
            artifactPort.seed(
                SESSION,
                info("art-ok", "ok.txt", "text/plain", "hash-ok"),
                CacArtifactDownload("ok".toByteArray(), "text/plain"),
            )
            artifactPort.seed(
                SESSION,
                info("art-bad", "bad.txt", "text/plain", "hash-bad"),
                CacArtifactDownload("bad".toByteArray(), "text/plain"),
            )
            artifactPort.downloadFailures["art-bad"] = IllegalStateException("daemon dropped")

            val result = useCase(SESSION, CHAT)

            assertEquals(listOf("art-bad"), result.failedArtifactIds)
            assertEquals(listOf("art-ok"), artifactPort.ackedArtifactIds)
            assertEquals(1, itemPort.observeAllItems().first().size)
        }

    @Test
    fun invoke_lockedVaultStoresNothingAndAcksNothing() =
        runTest {
            artifactPort.seed(
                SESSION,
                info("art-1", "secret.txt", "text/plain", "hash-1"),
                CacArtifactDownload("secret".toByteArray(), "text/plain"),
            )
            fileStore.failure = IllegalStateException("Encryption session locked")

            val result = useCase(SESSION, CHAT)

            assertEquals(listOf("art-1"), result.failedArtifactIds)
            assertTrue(artifactPort.ackedArtifactIds.isEmpty())
            assertTrue(itemPort.observeAllItems().first().isEmpty())
        }

    @Test
    fun invoke_imageLandsInMediaSegment() =
        runTest {
            artifactPort.seed(
                SESSION,
                info("art-img", "cat.png", "image/png", "hash-img"),
                CacArtifactDownload(byteArrayOf(1, 2, 3), "image/png"),
            )

            useCase(SESSION, CHAT)

            assertEquals(LibrarySegment.MEDIA, itemPort.observeAllItems().first().single().segment)
        }

    private suspend fun seedOriginMessage() {
        messagePort.saveMessage(
            Message(
                id = MessageId("msg-1"),
                chatId = ChatId(CHAT),
                content = com.browntowndev.enclave.domain.model.chat.Content(text = "done"),
                role = Role.ASSISTANT,
                messageState = MessageState.COMPLETE,
            ),
        )
    }

    private fun info(
        artifactId: String,
        filename: String,
        mime: String,
        sha256: String,
    ): CacArtifactInfo =
        CacArtifactInfo(
            artifactId = artifactId,
            filename = filename,
            mimeType = mime,
            sizeBytes = 10L,
            sha256 = sha256,
        )

    private companion object {
        const val SESSION: String = "sess-1"
        const val CHAT: String = "chat-1"
    }
}
