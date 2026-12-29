package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.core.testing.FakeCloudDocumentExtractor
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemStatePort
import com.browntowndev.enclave.core.testing.FakeLivingPublishGatePort
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LibraryToolUseCasesTest {
    private val itemPort = FakeLibraryItemPort()
    private val statePort = FakeLibraryItemStatePort()
    private val extractor = FakeCloudDocumentExtractor()
    private var nowMillis: Long = NOW
    private val clock =
        object : Clock {
            override fun currentTimeMillis(): Long = nowMillis
        }
    private val search = SearchLibraryItemsUseCase(itemPort)
    private val listRecent = ListRecentLibraryDocumentsUseCase(itemPort)
    private val attach = AttachLibraryDocumentUseCase(itemPort, extractor, clock)
    private val getAttached = GetAttachedLibraryDocumentUseCase(itemPort)
    private val ingest = IngestLibraryItemUseCase(itemPort, clock, FakeLivingPublishGatePort(), statePort)

    @Test
    fun search_findsDocumentByVagueTitleQueryFromFreshChat() =
        runTest {
            itemPort.seed(
                document(id = "budget-doc", title = "Household Budget Plan", modifiedAt = 300L),
                document(id = "travel-doc", title = "Japan Trip Notes", modifiedAt = 200L),
                document(id = "minutes-doc", title = "Team Meeting Minutes", modifiedAt = 100L),
            )

            val outcome = search(query = "my budget doc", limit = 5)

            assertEquals("budget-doc", outcome.candidates.first().item.id)
            assertEquals("Household Budget Plan", outcome.candidates.first().item.title)
            assertFalse(outcome.ambiguous)
            assertNull(outcome.guidance)
        }

    @Test
    fun search_matchesExtractedTextWhenTitleMisses() =
        runTest {
            itemPort.seed(
                document(
                    id = "rates-doc",
                    title = "Weekly Roundup",
                    modifiedAt = 100L,
                    extractedText = "Mortgage rates fell again this week as lenders compete.",
                ),
                document(id = "garden-doc", title = "Garden Calendar", modifiedAt = 200L),
            )

            val outcome = search(query = "mortgage rates", limit = 5)

            assertEquals(listOf("rates-doc"), outcome.candidates.map { it.item.id })
        }

    @Test
    fun search_closeTopCandidatesReportAmbiguousGuidance() =
        runTest {
            itemPort.seed(
                document(id = "budget-2025", title = "Budget 2025", modifiedAt = 200L),
                document(id = "budget-2026", title = "Budget 2026", modifiedAt = 300L),
                document(id = "travel-doc", title = "Japan Trip Notes", modifiedAt = 100L),
            )

            val outcome = search(query = "budget", limit = 5)

            assertEquals(2, outcome.candidates.size)
            assertTrue(outcome.ambiguous)
            assertNotNull(outcome.guidance)
            assertTrue(outcome.guidance.orEmpty().contains("ask which"))
        }

    @Test
    fun listRecent_returnsDocumentsNewestFirstAndSkipsMedia() =
        runTest {
            itemPort.seed(
                document(id = "old-doc", title = "Old", modifiedAt = 100L),
                document(id = "new-doc", title = "New", modifiedAt = 300L),
                document(id = "mid-doc", title = "Mid", modifiedAt = 200L),
                mediaItem(id = "cat-photo", title = "Cat", modifiedAt = 400L),
            )

            val listed = listRecent(limit = 10)

            assertEquals(listOf("new-doc", "mid-doc", "old-doc"), listed.map { it.id })
        }

    @Test
    fun attach_linksItemToChatAndReturnsStoredText() =
        runTest {
            itemPort.seed(
                document(
                    id = "budget-doc",
                    title = "Household Budget Plan",
                    modifiedAt = 100L,
                    extractedText = "Budget body text.",
                ),
            )

            val outcome =
                attach(itemId = "budget-doc", chatId = ChatId("chat-fresh"), messageId = MessageId("msg-attach"))

            assertNotNull(outcome)
            assertEquals("budget-doc", outcome?.item?.id)
            assertEquals("Budget body text.", outcome?.text)
            assertEquals(ChatId("chat-fresh"), outcome?.item?.provenance?.chatId)
            assertEquals(MessageId("msg-attach"), outcome?.item?.provenance?.messageId)
            assertEquals("budget-doc", getAttached(ChatId("chat-fresh"))?.id)
            assertNull(getAttached(ChatId("chat-other")))
        }

    @Test
    fun attach_unknownItemReturnsNull() =
        runTest {
            assertNull(attach(itemId = "missing", chatId = ChatId("chat-1"), messageId = MessageId("msg-1")))
        }

    @Test
    fun scenario_replaceIngestAfterAttachPreservesIdFolderPinAndState() =
        runTest {
            val created =
                ingest(
                    LibraryIngestRequest(
                        id = "shared-doc",
                        title = "Household Budget Plan",
                        mimeType = "application/pdf",
                        segment = LibrarySegment.DOCUMENTS,
                        provenance = LibraryProvenance(sourceKind = LibrarySourceKind.DOCGEN),
                        documentJson = "{\"title\":\"Household Budget Plan\"}",
                        folderId = "folder-home",
                    ),
                )
            assertEquals("shared-doc", created?.id)
            itemPort.setPinned("shared-doc", com.browntowndev.enclave.domain.model.library.LibraryPinTarget.LIBRARY, true)
            val savedState =
                LibraryItemState(itemId = "shared-doc", stateJson = "{\"categories\":[\"food\"]}", updatedAtMillis = 42L)
            assertTrue(SaveLibraryItemInteractiveStateUseCase(statePort)(savedState))

            val attached =
                attach(itemId = "shared-doc", chatId = ChatId("chat-new"), messageId = MessageId("msg-attach"))
            assertNotNull(attached)

            val replaced =
                ingest(
                    LibraryIngestRequest(
                        id = "artifact-v2",
                        replacesItemId = "shared-doc",
                        title = "Household Budget Plan v2",
                        mimeType = "application/pdf",
                        segment = LibrarySegment.DOCUMENTS,
                        provenance =
                            LibraryProvenance(
                                sourceKind = LibrarySourceKind.DOCGEN,
                                chatId = ChatId("chat-new"),
                                messageId = MessageId("msg-gen"),
                            ),
                        documentJson = "{\"title\":\"Household Budget Plan v2\"}",
                    ),
                )

            assertEquals("shared-doc", replaced?.id)
            assertEquals("folder-home", replaced?.folderId)
            assertTrue(replaced?.pinnedInLibrary == true)
            assertEquals(1, itemPort.observeAllItems().first().size)
            assertEquals(savedState, statePort.getState("shared-doc"))
            assertEquals("shared-doc", getAttached(ChatId("chat-new"))?.id)
        }

    @Test
    fun editContext_carriesAttachedIdStateAndSchema() =
        runTest {
            itemPort.seed(
                document(
                    id = "living-doc",
                    title = "Living Budget",
                    modifiedAt = 100L,
                    chatId = ChatId("chat-live"),
                    stateSchemaJson = "{\"version\":1,\"keys\":{}}",
                    lastOpenedAt = 9L,
                ),
            )
            statePort.saveState(LibraryItemState("living-doc", "{\"balance\":10}", 7L))
            val buildContext = BuildLivingDocumentEditContextUseCase(getAttached, statePort)

            val context = buildContext(ChatId("chat-live"))

            assertNotNull(context)
            assertEquals("living-doc", context?.replacesItemId)
            assertEquals("Living Budget", context?.title)
            assertEquals("{\"balance\":10}", context?.currentStateJson)
            assertEquals("{\"version\":1,\"keys\":{}}", context?.schemaJson)
        }

    @Test
    fun editContext_isNullWithoutAttachment() =
        runTest {
            val buildContext = BuildLivingDocumentEditContextUseCase(getAttached, statePort)

            assertNull(buildContext(ChatId("chat-empty")))
        }

    @Test
    fun getAttached_originCreatedNeverOpenedDoesNotCount() =
        runTest {
            itemPort.seed(
                document(id = "origin-doc", title = "Origin", modifiedAt = 100L, chatId = ChatId("chat-x")),
            )

            assertNull(getAttached(ChatId("chat-x")))
        }

    @Test
    fun getAttached_latestAttachWinsOverModifiedAt() =
        runTest {
            itemPort.seed(
                document(id = "doc-a", title = "Newer Modified", modifiedAt = 300L),
                document(id = "doc-b", title = "Older Modified", modifiedAt = 100L),
            )
            nowMillis = 1_000L
            attach(itemId = "doc-a", chatId = ChatId("chat-x"), messageId = MessageId("msg-a"))
            nowMillis = 2_000L
            attach(itemId = "doc-b", chatId = ChatId("chat-x"), messageId = MessageId("msg-b"))

            assertEquals("doc-b", getAttached(ChatId("chat-x"))?.id)
        }

    @Test
    fun attach_longTextIsBoundedWithTruncationMarker() =
        runTest {
            itemPort.seed(
                document(
                    id = "long-doc",
                    title = "Long",
                    modifiedAt = 100L,
                    extractedText = "x".repeat(9_000),
                ),
            )

            val outcome = attach(itemId = "long-doc", chatId = ChatId("chat-x"), messageId = MessageId("msg-1"))

            assertTrue(outcome?.text?.endsWith("[truncated]") == true)
            assertTrue((outcome?.text?.length ?: 0) <= 8_012)
        }

    @Test
    fun attach_rejectsMediaItem() =
        runTest {
            itemPort.seed(mediaItem(id = "cat-photo", title = "Cat", modifiedAt = 100L))

            assertNull(attach(itemId = "cat-photo", chatId = ChatId("chat-x"), messageId = MessageId("msg-1")))
        }

    @Test
    fun search_limitOneStillReportsAmbiguity() =
        runTest {
            itemPort.seed(
                document(id = "budget-2025", title = "Budget 2025", modifiedAt = 200L),
                document(id = "budget-2026", title = "Budget 2026", modifiedAt = 300L),
            )

            val outcome = search(query = "budget", limit = 1)

            assertEquals(1, outcome.candidates.size)
            assertTrue(outcome.ambiguous)
        }

    @Test
    fun search_cjkQueryMatchesTitle() =
        runTest {
            itemPort.seed(document(id = "cjk-doc", title = "预算计划表", modifiedAt = 100L))

            val outcome = search(query = "预算", limit = 5)

            assertEquals(listOf("cjk-doc"), outcome.candidates.map { it.item.id })
        }

    @Test
    fun search_duplicateQueryTokensCountOnce() =
        runTest {
            itemPort.seed(document(id = "budget-doc", title = "Household Budget Plan", modifiedAt = 100L))

            // Word order avoids the full-query title bonus in both queries,
            // so only the deduped token hits contribute.
            val single = search(query = "plan budget", limit = 5)
            val doubled = search(query = "budget budget plan", limit = 5)

            assertEquals(single.candidates.first().score, doubled.candidates.first().score)
        }

    @Test
    fun search_titleHitOutweighsBodyRepeats() =
        runTest {
            itemPort.seed(
                document(id = "title-doc", title = "Budget Overview", modifiedAt = 100L),
                document(
                    id = "body-doc",
                    title = "Weekly Notes",
                    modifiedAt = 200L,
                    extractedText = "budget budget budget budget budget budget budget budget",
                ),
            )

            val outcome = search(query = "budget", limit = 5)

            assertEquals("title-doc", outcome.candidates.first().item.id)
            assertEquals("body-doc", outcome.candidates[1].item.id)
        }

    @Test
    fun search_zeroHitCarriesBrowseGuidance() =
        runTest {
            itemPort.seed(document(id = "budget-doc", title = "Household Budget Plan", modifiedAt = 100L))

            val outcome = search(query = "zzznomatch", limit = 5)

            assertTrue(outcome.candidates.isEmpty())
            assertFalse(outcome.ambiguous)
            assertTrue(outcome.guidance.orEmpty().contains("list_library_documents"))
        }

    private fun document(
        id: String,
        title: String,
        modifiedAt: Long,
        extractedText: String? = null,
        chatId: ChatId? = null,
        stateSchemaJson: String? = null,
        lastOpenedAt: Long? = null,
    ): LibraryItem =
        LibraryItem(
            id = id,
            title = title,
            mimeType = "text/html",
            segment = LibrarySegment.DOCUMENTS,
            createdAt = modifiedAt,
            modifiedAt = modifiedAt,
            lastOpenedAt = lastOpenedAt,
            provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, chatId = chatId),
            extractedText = extractedText,
            stateSchemaJson = stateSchemaJson,
        )

    private fun mediaItem(
        id: String,
        title: String,
        modifiedAt: Long,
    ): LibraryItem =
        LibraryItem(
            id = id,
            title = title,
            mimeType = "image/png",
            segment = LibrarySegment.MEDIA,
            createdAt = modifiedAt,
            modifiedAt = modifiedAt,
            provenance = LibraryProvenance(sourceKind = LibrarySourceKind.STUDIO_MEDIA),
        )

    private companion object {
        const val NOW: Long = 1_700_000_100_000L
    }
}
