package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase
import com.browntowndev.enclave.core.testing.FakeCacArtifactPort
import com.browntowndev.enclave.core.testing.FakeLibraryFileStorePort
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemStatePort
import com.browntowndev.enclave.core.testing.FakeLivingPublishGatePort
import com.browntowndev.enclave.core.testing.FakeLibraryItemTitlePort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.cac.CacArtifactDownload
import com.browntowndev.enclave.domain.model.cac.CacArtifactInfo
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifest
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifestItem
import com.browntowndev.enclave.domain.model.cac.CacStateMigrations
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.application.port.cac.CacArtifactPort
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.security.MessageDigest

class IngestCacSessionArtifactsUseCaseTest {
    private val artifactPort = FakeCacArtifactPort()
    private val itemPort = FakeLibraryItemPort()
    private val fileStore = FakeLibraryFileStorePort()
    private val titlePort = FakeLibraryItemTitlePort()
    private val messagePort = FakeMessagePort()
    private val statePort = FakeLibraryItemStatePort()
    private val gatePort = FakeLivingPublishGatePort()
    private val ingest = IngestLibraryItemUseCase(itemPort, TestClock(5_000L), gatePort, statePort)

    init {
        itemPort.atomicStatePort = statePort
    }
    private val useCase =
        IngestCacSessionArtifactsUseCase(artifactPort, ingest, fileStore, titlePort, messagePort)

    @Test
    fun invoke_pdfAndHtmlLandWithProvenanceAndAck() =
        runTest {
            seedOriginMessage()
            titlePort.title = "Annual Report"
            seedBytes("art-pdf", "report.pdf", "application/pdf", "%PDF-1.7 bytes".toByteArray())
            seedBytes("art-html", "page.html", "text/html", "<title>Landing</title>".toByteArray())

            val result = useCase(SESSION, CHAT)

            assertTrue(result.isFullyDrained)
            assertEquals(setOf("art-pdf", "art-html"), artifactPort.ackedArtifactIds.toSet())
            val items = itemPort.observeAllItems().first()
            assertEquals(2, items.size)
            val pdf = items.first { it.filenameOrTitle() == "Annual Report" }
            assertEquals(LibrarySegment.DOCUMENTS, pdf.segment)
            assertEquals(SESSION, pdf.provenance.sessionId)
            assertEquals(ChatId(CHAT), pdf.provenance.chatId)
            assertEquals(MessageId("msg-1"), pdf.provenance.messageId)
            assertTrue(itemPort.upsertSidecarBytes.all { it == null })
        }

    @Test
    fun invoke_manifestPairsSidecarAndIsNotKept() =
        runTest {
            artifactPort.manifestsByArtifactId["art-manifest"] =
                CacOutboxManifest(
                    listOf(
                        CacOutboxManifestItem(
                            filename = "deck.docx",
                            replacesItemId = "deck-item",
                            schemaVersion = 1,
                        ),
                    ),
                )
            seedBytes("art-manifest", "outbox-manifest.json", "application/json", "{}".toByteArray())
            seedBytes("art-deck", "deck.docx", DOCX_MIME, "docx-bytes".toByteArray())
            seedBytes("art-sidecar", "deck.docx.preview.pdf", "application/pdf", "sidecar-pdf".toByteArray())

            val result = useCase(SESSION, CHAT)

            assertTrue(result.isFullyDrained)
            val items = itemPort.observeAllItems().first()
            assertEquals(1, items.size)
            assertEquals("deck-item", items.single().id)
            assertEquals(1, items.single().schemaVersion)
            assertEquals(setOf("art-deck", "art-sidecar", "art-manifest"), artifactPort.ackedArtifactIds.toSet())
            assertTrue(itemPort.upsertSidecarBytes.any { it?.contentEquals("sidecar-pdf".toByteArray()) == true })
        }

    @Test
    fun invoke_manifestReplacesKeepsExistingIdFolderAndPin() =
        runTest {
            itemPort.seed(
                LibraryItem(
                    id = "deck-item",
                    title = "Old Deck",
                    mimeType = DOCX_MIME,
                    segment = LibrarySegment.DOCUMENTS,
                    folderId = "folder-decks",
                    pinnedInLibrary = true,
                    createdAt = 10L,
                    modifiedAt = 20L,
                    provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "sess-0"),
                ),
            )
            artifactPort.manifestsByArtifactId["art-manifest"] =
                CacOutboxManifest(
                    listOf(
                        CacOutboxManifestItem(
                            filename = "deck.docx",
                            replacesItemId = "deck-item",
                            schemaVersion = 2,
                        ),
                    ),
                )
            seedBytes("art-manifest", "outbox-manifest.json", "application/json", "{}".toByteArray())
            seedBytes("art-deck", "deck.docx", DOCX_MIME, "docx-v2".toByteArray())

            val result = useCase(SESSION, CHAT)

            assertTrue(result.isFullyDrained)
            val items = itemPort.observeAllItems().first()
            assertEquals(1, items.size)
            assertEquals("deck-item", items.single().id)
            assertEquals("folder-decks", items.single().folderId)
            assertTrue(items.single().pinnedInLibrary)
            assertEquals(2, items.single().schemaVersion)
            assertEquals(ChatId(CHAT), items.single().provenance.chatId)
        }

    @Test
    fun invoke_manifestStaysUnackedWhenAFileFails() =
        runTest {
            artifactPort.manifestsByArtifactId["art-manifest"] =
                CacOutboxManifest(listOf(CacOutboxManifestItem(filename = "bad.txt", replacesItemId = "kept-item")))
            seedBytes("art-manifest", "outbox-manifest.json", "application/json", "{}".toByteArray())
            seedBytes("art-bad", "bad.txt", "text/plain", "bad".toByteArray())
            artifactPort.downloadFailures["art-bad"] = IllegalStateException("daemon dropped")

            val result = useCase(SESSION, CHAT)

            assertEquals(listOf("art-bad"), result.failedArtifactIds)
            assertTrue(artifactPort.ackedArtifactIds.isEmpty())
        }

    @Test
    fun invoke_invalidManifestCountsFailedAndIsNotAcked() =
        runTest {
            artifactPort.manifestsByArtifactId["art-manifest"] = null
            seedBytes("art-manifest", "outbox-manifest.json", "application/json", "{}".toByteArray())
            seedBytes("art-ok", "ok.txt", "text/plain", "ok".toByteArray())

            val result = useCase(SESSION, CHAT)

            assertEquals(listOf("art-manifest"), result.failedArtifactIds)
            assertEquals(listOf("art-ok"), artifactPort.ackedArtifactIds)
            assertEquals(1, itemPort.observeAllItems().first().size)
        }

    @Test
    fun invoke_orphanSidecarIsDrainedByDiscardAck() =
        runTest {
            seedBytes("art-sidecar", "ghost.docx.preview.pdf", "application/pdf", "twin".toByteArray())

            val result = useCase(SESSION, CHAT)

            assertTrue(result.isFullyDrained)
            assertEquals(listOf("art-sidecar"), artifactPort.ackedArtifactIds)
            assertTrue(itemPort.observeAllItems().first().isEmpty())
        }

    @Test
    fun invoke_shaMismatchFailsWithoutStoreOrAck() =
        runTest {
            val bytes = "tampered".toByteArray()
            artifactPort.seed(
                SESSION,
                CacArtifactInfo("art-1", "data.txt", "text/plain", bytes.size.toLong(), "0".repeat(64)),
                CacArtifactDownload(bytes, "text/plain"),
            )

            val result = useCase(SESSION, CHAT)

            assertEquals(listOf("art-1"), result.failedArtifactIds)
            assertTrue(fileStore.storedFiles.isEmpty())
            assertTrue(artifactPort.ackedArtifactIds.isEmpty())
        }

    @Test
    fun invoke_ackFalseCountsFailedForRetryDedupe() =
        runTest {
            seedBytes("art-1", "notes.txt", "text/plain", "hello".toByteArray())
            artifactPort.ackResults["art-1"] = false

            val result = useCase(SESSION, CHAT)

            assertEquals(listOf("art-1"), result.failedArtifactIds)
            assertEquals(1, itemPort.observeAllItems().first().size)

            artifactPort.ackResults["art-1"] = true
            val retry = useCase(SESSION, CHAT)
            assertTrue(retry.isFullyDrained)
            assertEquals(1, itemPort.observeAllItems().first().size)
        }

    @Test
    fun invoke_repeatPullDedupesBySessionAndHash() =
        runTest {
            seedBytes("art-1", "notes.txt", "text/plain", "hello".toByteArray())

            useCase(SESSION, CHAT)
            val second = useCase(SESSION, CHAT)

            assertTrue(second.isFullyDrained)
            assertEquals(1, itemPort.observeAllItems().first().size)
        }

    @Test
    fun invoke_downloadFailureLeavesArtifactUnackedForResume() =
        runTest {
            seedBytes("art-ok", "ok.txt", "text/plain", "ok".toByteArray())
            seedBytes("art-bad", "bad.txt", "text/plain", "bad".toByteArray())
            artifactPort.downloadFailures["art-bad"] = IllegalStateException("daemon dropped")

            val result = useCase(SESSION, CHAT)

            assertEquals(listOf("art-bad"), result.failedArtifactIds)
            assertEquals(listOf("art-ok"), artifactPort.ackedArtifactIds)
            assertEquals(1, itemPort.observeAllItems().first().size)
        }

    @Test
    fun invoke_lockedVaultStoresNothingAndAcksNothing() =
        runTest {
            seedBytes("art-1", "secret.txt", "text/plain", "secret".toByteArray())
            fileStore.failure = IllegalStateException("Encryption session locked")

            val result = useCase(SESSION, CHAT)

            assertEquals(listOf("art-1"), result.failedArtifactIds)
            assertTrue(artifactPort.ackedArtifactIds.isEmpty())
            assertTrue(itemPort.observeAllItems().first().isEmpty())
        }

    @Test
    fun invoke_imageLandsInMediaSegment() =
        runTest {
            seedBytes("art-img", "cat.png", "image/png", byteArrayOf(1, 2, 3))

            useCase(SESSION, CHAT)

            assertEquals(LibrarySegment.MEDIA, itemPort.observeAllItems().first().single().segment)
        }

    @Test
    fun invoke_explicitOriginMessageWinsOverResolution() =
        runTest {
            seedOriginMessage()
            seedBytes("art-1", "notes.txt", "text/plain", "hello".toByteArray())

            useCase(SESSION, CHAT, MessageId("msg-explicit"))

            assertEquals(
                MessageId("msg-explicit"),
                itemPort.observeAllItems().first().single().provenance.messageId,
            )
        }


    @Test
    fun invoke_gateRefusedArtifactIsConsumedUnpublishedAndStagedFileDiscarded() =
        runTest {
            seedLivingV1()
            seedWitcherV2(migration = null)

            val result = useCase(SESSION, CHAT)

            assertEquals(listOf("art-v2"), result.gateFailed.map { it.artifactId })
            assertTrue(result.isFullyDrained)
            assertTrue(result.ingestedItemIds.isEmpty())
            assertEquals(setOf("art-v2", "art-manifest"), artifactPort.ackedArtifactIds.toSet())
            assertTrue(fileStore.discardedUris.isNotEmpty())
            val kept = itemPort.getItemById("witcher-doc")
            assertEquals("file:///v1.html", kept?.localUri)
            assertEquals(1, kept?.schemaVersion)
            assertEquals(V1_STATE, statePort.getState("witcher-doc")?.stateJson)
        }

    @Test
    fun invoke_gatePassedArtifactPublishesMigratedState() =
        runTest {
            seedLivingV1()
            seedWitcherV2(migration = CacStateMigrations(renames = mapOf("discovered" to "met")))

            val result = useCase(SESSION, CHAT)

            assertTrue(result.isFullyDrained)
            assertTrue(result.gateFailed.isEmpty())
            val kept = itemPort.getItemById("witcher-doc")
            assertEquals(2, kept?.schemaVersion)
            val stateJson = statePort.getState("witcher-doc")?.stateJson.orEmpty()
            assertTrue(stateJson.contains("\"met\":true"), stateJson)
            assertTrue(!stateJson.contains("discovered"), stateJson)
        }

    @Test
    fun invoke_gateRefusalPostsChatNoticeWithReasons() =
        runTest {
            seedOriginMessage()
            seedLivingV1()
            seedWitcherV2(migration = null)

            useCase(SESSION, CHAT)

            val notice = messagePort.messages().single { it.content.text.contains("refused a document update") }
            assertTrue(notice.content.text.contains("UNMIGRATED_STATE_KEY"), notice.content.text)
            assertTrue(notice.content.text.contains("journal.html"), notice.content.text)
        }

    @Test
    fun invoke_transientLoadErrorStaysUnackedForRetryWithoutDiscardOrNotice() =
        runTest {
            seedOriginMessage()
            seedLivingV1()
            seedWitcherV2(migration = CacStateMigrations(renames = mapOf("discovered" to "met")))
            gatePort.loadErrors = listOf("TypeError: busy")

            val result = useCase(SESSION, CHAT)

            assertEquals(listOf("art-v2"), result.failedArtifactIds)
            assertTrue(!result.isFullyDrained)
            assertEquals(listOf("LOAD_ERROR"), result.gateFailed.single().reasons.map { it.reason.name })
            assertTrue(artifactPort.ackedArtifactIds.isEmpty())
            assertTrue(fileStore.discardedUris.isEmpty())
            assertTrue(messagePort.messages().none { it.content.text.contains("refused a document update") })
            assertEquals("file:///v1.html", itemPort.getItemById("witcher-doc")?.localUri)
            assertEquals(V1_STATE, statePort.getState("witcher-doc")?.stateJson)
        }

    @Test
    fun invoke_gateRefusedStagedCollisionWithLiveUriIsNotDiscarded() =
        runTest {
            seedOriginMessage()
            seedLivingV1()
            seedWitcherV2(migration = null)
            fileStore.uriOverride = "file:///v1.html"

            val result = useCase(SESSION, CHAT)

            assertEquals(1, result.gateFailed.size)
            assertTrue(fileStore.discardedUris.isEmpty())
            assertEquals(setOf("art-v2", "art-manifest"), artifactPort.ackedArtifactIds.toSet())
        }

    @Test
    fun invoke_samePathChangedBytes_overwritesSameEntryInPlace() =
        runTest {
            seedBytes("art-1", "notes.txt", "text/plain", "v1".toByteArray())

            useCase(SESSION, CHAT)
            val first = itemPort.observeAllItems().first().single()
            resetSessionArtifacts()
            seedBytes("art-2", "notes.txt", "text/plain", "v2-longer".toByteArray())

            val result = useCase(SESSION, CHAT)

            assertTrue(result.isFullyDrained)
            val items = itemPort.observeAllItems().first()
            assertEquals(1, items.size)
            assertEquals(first.id, items.single().id)
            assertEquals(sha256Hex("v2-longer".toByteArray()), items.single().contentHash)
            assertTrue(items.single().localUri != first.localUri)
        }

    @Test
    fun invoke_differentPathAndDifferentSession_staySeparateEntries() =
        runTest {
            seedBytes("art-1", "notes.txt", "text/plain", "same-bytes".toByteArray())
            seedBytes("art-2", "other.txt", "text/plain", "same-bytes".toByteArray())

            useCase(SESSION, CHAT)
            assertEquals(2, itemPort.observeAllItems().first().size)

            seedBytesOtherSession("art-3", "notes.txt", "same-bytes".toByteArray())
            useCase(SESSION_OTHER, CHAT)
            assertEquals(3, itemPort.observeAllItems().first().size)
        }

    @Test
    fun invoke_nestedPath_overwritesSameEntry() =
        runTest {
            seedBytes("art-1", "sub/doc.txt", "text/plain", "nested-v1".toByteArray())

            useCase(SESSION, CHAT)
            val first = itemPort.observeAllItems().first().single()
            resetSessionArtifacts()
            seedBytes("art-2", "sub/doc.txt", "text/plain", "nested-v2".toByteArray())

            useCase(SESSION, CHAT)

            val items = itemPort.observeAllItems().first()
            assertEquals(1, items.size)
            assertEquals(first.id, items.single().id)
            assertEquals(sha256Hex("nested-v2".toByteArray()), items.single().contentHash)
        }

    @Test
    fun invoke_htmlManifestVersion_updatesOnEntryAndClearsOnOpaqueOverwrite() =
        runTest {
            seedHtmlWithManifest("art-m1", "art-h1", schemaVersion = 3, schemaHash = "hash-3", body = "one")
            useCase(SESSION, CHAT)
            val first = itemPort.observeAllItems().first().single()
            assertEquals(3, first.schemaVersion)
            assertEquals("hash-3", first.schemaHash)

            resetSessionArtifacts()
            seedHtmlWithManifest("art-m2", "art-h2", schemaVersion = 4, schemaHash = "hash-4", body = "two")
            useCase(SESSION, CHAT)
            val second = itemPort.observeAllItems().first().single()
            assertEquals(1, itemPort.observeAllItems().first().size)
            assertEquals(first.id, second.id)
            assertEquals(4, second.schemaVersion)
            assertEquals("hash-4", second.schemaHash)

            resetSessionArtifacts()
            seedBytes("art-h3", "page.html", "text/html", "<html><body>three</body></html>".toByteArray())
            useCase(SESSION, CHAT)
            val third = itemPort.observeAllItems().first().single()
            assertEquals(1, itemPort.observeAllItems().first().size)
            assertEquals(first.id, third.id)
            assertEquals(null, third.schemaVersion)
            assertEquals(null, third.schemaHash)
        }

    @Test
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun invoke_sameSessionSerializesAcrossInstances_diffSessionRunsParallel() =
        runTest {
            seedBytes("art-1", "notes.txt", "text/plain", "hello".toByteArray())
            seedBytesOtherSession("art-2", "other.txt", "other".toByteArray())
            val blockingPort = BlockingListPort(artifactPort, blockedSession = SESSION)
            val useCaseA =
                IngestCacSessionArtifactsUseCase(blockingPort, ingest, fileStore, titlePort, messagePort)
            val useCaseB =
                IngestCacSessionArtifactsUseCase(blockingPort, ingest, fileStore, titlePort, messagePort)

            val first = async { useCaseA(SESSION, CHAT) }
            blockingPort.entered.await()
            val second = async { useCaseB(SESSION, CHAT) }
            val other = async { useCaseB(SESSION_OTHER, CHAT) }
            runCurrent()

            // The second same-session ingest waits on the shared serializer
            // before it can list artifacts; the other session runs free.
            assertEquals(1, blockingPort.activeFor(SESSION))
            assertTrue(other.isCompleted)

            blockingPort.release.complete(Unit)
            first.await()
            second.await()

            assertEquals(1, blockingPort.maxConcurrentFor(SESSION))
        }

    private fun resetSessionArtifacts() {
        artifactPort.artifactsBySession[SESSION]?.clear()
    }

    private fun seedHtmlWithManifest(
        manifestArtifactId: String,
        htmlArtifactId: String,
        schemaVersion: Int,
        schemaHash: String,
        body: String,
    ) {
        artifactPort.manifestsByArtifactId[manifestArtifactId] =
            CacOutboxManifest(
                listOf(
                    CacOutboxManifestItem(
                        filename = "page.html",
                        schemaVersion = schemaVersion,
                        schemaHash = schemaHash,
                    ),
                ),
            )
        seedBytes(manifestArtifactId, "outbox-manifest.json", "application/json", "{}".toByteArray())
        seedBytes(htmlArtifactId, "page.html", "text/html", "<html><body>$body</body></html>".toByteArray())
    }

    private fun seedBytesOtherSession(
        artifactId: String,
        filename: String,
        bytes: ByteArray,
    ) {
        val sha = sha256Hex(bytes)
        artifactPort.seed(
            SESSION_OTHER,
            CacArtifactInfo(artifactId, filename, "text/plain", bytes.size.toLong(), sha),
            CacArtifactDownload(bytes, "text/plain"),
        )
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private suspend fun seedLivingV1() {
        itemPort.seed(
            LibraryItem(
                id = "witcher-doc",
                title = "Witcher Journal",
                mimeType = "text/html",
                segment = LibrarySegment.DOCUMENTS,
                createdAt = 10L,
                modifiedAt = 20L,
                provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "sess-0"),
                localUri = "file:///v1.html",
                stateSchemaJson = V1_SCHEMA,
                schemaVersion = 1,
                schemaHash = "v1-hash",
            ),
        )
        statePort.saveState(LibraryItemState("witcher-doc", V1_STATE, updatedAtMillis = 100L))
    }

    private fun seedWitcherV2(migration: CacStateMigrations?) {
        artifactPort.manifestsByArtifactId["art-manifest"] =
            CacOutboxManifest(
                listOf(
                    CacOutboxManifestItem(
                        filename = "journal.html",
                        replacesItemId = "witcher-doc",
                        schemaVersion = 2,
                        migrations = migration,
                    ),
                ),
            )
        seedBytes("art-manifest", "outbox-manifest.json", "application/json", "{}".toByteArray())
        seedBytes("art-v2", "journal.html", "text/html", V2_HTML.toByteArray())
    }

    private fun seedBytes(
        artifactId: String,
        filename: String,
        mime: String,
        bytes: ByteArray,
    ) {
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        artifactPort.seed(
            SESSION,
            CacArtifactInfo(artifactId, filename, mime, bytes.size.toLong(), sha),
            CacArtifactDownload(bytes, mime),
        )
    }

    private suspend fun seedOriginMessage() {
        messagePort.saveMessage(
            Message(
                id = MessageId("msg-1"),
                chatId = ChatId(CHAT),
                content = Content(text = "done"),
                role = Role.ASSISTANT,
                messageState = MessageState.COMPLETE,
            ),
        )
    }

    private fun com.browntowndev.enclave.domain.model.library.LibraryItem.filenameOrTitle(): String = title

    private companion object {
        const val SESSION: String = "sess-1"
        const val SESSION_OTHER: String = "sess-2"
        const val CHAT: String = "chat-1"
        const val V1_STATE: String = "{\"discovered\":true,\"name\":\"Ciri\"}"
        const val V1_SCHEMA: String =
            "{\"version\":1,\"keys\":{\"discovered\":{\"type\":\"boolean\",\"default\":false}," +
                "\"name\":{\"type\":\"string\",\"default\":\"\" }}}"
        const val V2_HTML: String =
            "<!DOCTYPE html><html><head>" +
                "<script type=\"application/json\" data-cac-state-schema>" +
                "{\"version\":2,\"keys\":{\"met\":{\"type\":\"boolean\",\"default\":false}," +
                "\"name\":{\"type\":\"string\",\"default\":\"\"}}}" +
                "</script></head><body><script>const s = window.CACBridge.getState();</script></body></html>"
        const val DOCX_MIME: String =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    }
}

/**
 * Artifact port whose listing for one session blocks on [release], so a
 * test can hold one ingest inside its critical section deterministically.
 */
private class BlockingListPort(
    private val delegate: FakeCacArtifactPort,
    private val blockedSession: String,
) : CacArtifactPort {
    val entered = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()

    private val activeBySession = mutableMapOf<String, Int>()
    private val maxBySession = mutableMapOf<String, Int>()

    fun activeFor(sessionId: String): Int = synchronized(this) { activeBySession[sessionId] ?: 0 }

    fun maxConcurrentFor(sessionId: String): Int = synchronized(this) { maxBySession[sessionId] ?: 0 }

    override suspend fun listArtifacts(sessionId: String): List<CacArtifactInfo> {
        if (sessionId == blockedSession) {
            synchronized(this) {
                val active = (activeBySession[sessionId] ?: 0) + 1
                activeBySession[sessionId] = active
                maxBySession[sessionId] = maxOf(maxBySession[sessionId] ?: 0, active)
            }
            entered.complete(Unit)
            try {
                release.await()
            } finally {
                synchronized(this) {
                    activeBySession[sessionId] = (activeBySession[sessionId] ?: 1) - 1
                }
            }
        }
        return delegate.listArtifacts(sessionId)
    }

    override suspend fun downloadArtifact(
        sessionId: String,
        artifactId: String,
    ): CacArtifactDownload = delegate.downloadArtifact(sessionId, artifactId)

    override suspend fun fetchOutboxManifest(
        sessionId: String,
        artifactId: String,
    ): CacOutboxManifest? = delegate.fetchOutboxManifest(sessionId, artifactId)

    override suspend fun ackArtifact(
        sessionId: String,
        artifactId: String,
    ): Boolean = delegate.ackArtifact(sessionId, artifactId)
}
