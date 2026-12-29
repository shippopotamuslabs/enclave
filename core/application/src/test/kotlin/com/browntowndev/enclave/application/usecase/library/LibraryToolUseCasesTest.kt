package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.core.testing.FakeCloudDocumentExtractor
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemStatePort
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
    private val clock =
        object : Clock {
            override fun currentTimeMillis(): Long = NOW
        }
    private val search = SearchLibraryItemsUseCase(itemPort)
    private val listRecent = ListRecentLibraryDocumentsUseCase(itemPort)
    private val attach = AttachLibraryDocumentUseCase(itemPort, extractor)
    private val getAttached = GetAttachedLibraryDocumentUseCase(itemPort)
    private val ingest = IngestLibraryItemUseCase(itemPort, clock)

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
                ),
            )
            statePort.saveState(LibraryItemState("living-doc", "{\"balance\":10}", 7L))
            val buildContext = BuildLivingDocumentEditContextUseCase(getAttached, statePort)

            val context = buildContext("chat-live")

            assertNotNull(context)
            assertEquals("living-doc", context?.replacesItemId)
            assertEquals("{\"balance\":10}", context?.currentStateJson)
            assertEquals("{\"version\":1,\"keys\":{}}", context?.schemaJson)
        }

    @Test
    fun editContext_isNullWithoutAttachment() =
        runTest {
            val buildContext = BuildLivingDocumentEditContextUseCase(getAttached, statePort)

            assertNull(buildContext("chat-empty"))
        }

    private fun document(
        id: String,
        title: String,
        modifiedAt: Long,
        extractedText: String? = null,
        chatId: ChatId? = null,
        stateSchemaJson: String? = null,
    ): LibraryItem =
        LibraryItem(
            id = id,
            title = title,
            mimeType = "text/html",
            segment = LibrarySegment.DOCUMENTS,
            createdAt = modifiedAt,
            modifiedAt = modifiedAt,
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
