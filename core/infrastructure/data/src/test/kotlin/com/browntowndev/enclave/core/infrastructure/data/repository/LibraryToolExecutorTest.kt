package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.media.FileAttachmentMetadata
import com.browntowndev.enclave.application.usecase.library.AttachLibraryDocumentUseCase
import com.browntowndev.enclave.application.usecase.library.ListRecentLibraryDocumentsUseCase
import com.browntowndev.enclave.application.usecase.library.SearchLibraryItemsUseCase
import com.browntowndev.enclave.core.testing.FakeCloudDocumentExtractor
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LibraryToolExecutorTest {
    private val itemPort = FakeLibraryItemPort()
    private val extractor = FakeCloudDocumentExtractor()
    private val executor =
        LibraryToolExecutor(
            searchLibraryItems = SearchLibraryItemsUseCase(itemPort),
            listRecentLibraryDocuments = ListRecentLibraryDocumentsUseCase(itemPort),
            attachLibraryDocument = AttachLibraryDocumentUseCase(itemPort, extractor, com.browntowndev.enclave.core.testing.TestClock(10_000L)),
        )

    @Test
    fun search_returnsRankedCandidatesWithScores() =
        runTest {
            itemPort.seed(
                document(id = "budget-doc", title = "Household Budget Plan", modifiedAt = 300L),
                document(id = "travel-doc", title = "Japan Trip Notes", modifiedAt = 200L),
            )

            val result = executor.execute(request(toolName = ToolDefinition.SEARCH_LIBRARY.name, argumentsJson = """{"query":"budget"}"""))
            val json = Json.parseToJsonElement(result.resultJson).jsonObject
            val candidates = json.getValue("candidates").jsonArray

            assertEquals(1, candidates.size)
            assertEquals("budget-doc", candidates[0].jsonObject.getValue("item_id").jsonPrimitive.content)
            assertEquals("Household Budget Plan", candidates[0].jsonObject.getValue("title").jsonPrimitive.content)
            assertEquals(false, json.getValue("ambiguous").jsonPrimitive.boolean)
        }

    @Test
    fun search_closeCandidatesCarryAskTheUserGuidance() =
        runTest {
            itemPort.seed(
                document(id = "budget-2025", title = "Budget 2025", modifiedAt = 200L),
                document(id = "budget-2026", title = "Budget 2026", modifiedAt = 300L),
            )

            val result = executor.execute(request(toolName = ToolDefinition.SEARCH_LIBRARY.name, argumentsJson = """{"query":"budget"}"""))
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertEquals(true, json.getValue("ambiguous").jsonPrimitive.boolean)
            assertTrue(json.getValue("guidance").jsonPrimitive.contentOrNull.orEmpty().contains("ask which"))
        }

    @Test
    fun list_returnsRecentDocuments() =
        runTest {
            itemPort.seed(document(id = "old-doc", title = "Old", modifiedAt = 100L))

            val result =
                executor.execute(request(toolName = ToolDefinition.LIST_LIBRARY_DOCUMENTS.name, argumentsJson = "{}"))
            val json = Json.parseToJsonElement(result.resultJson).jsonObject
            val documents = json.getValue("documents").jsonArray

            assertEquals(1, documents.size)
            assertEquals("old-doc", documents[0].jsonObject.getValue("item_id").jsonPrimitive.content)
        }

    @Test
    fun attach_returnsPickedTitleTextAndLinksChat() =
        runTest {
            itemPort.seed(
                document(
                    id = "budget-doc",
                    title = "Household Budget Plan",
                    modifiedAt = 100L,
                    extractedText = "Budget body text.",
                ),
            )

            val result =
                executor.execute(
                    request(
                        toolName = ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name,
                        argumentsJson = """{"item_id":"budget-doc"}""",
                        assistantMessageId = MessageId("msg-attach"),
                    ),
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertEquals(true, json.getValue("attached").jsonPrimitive.boolean)
            assertEquals("Household Budget Plan", json.getValue("title").jsonPrimitive.content)
            assertTrue(json.getValue("guidance").jsonPrimitive.content.contains("Updating: Household Budget Plan"))
            assertEquals("Budget body text.", json.getValue("text").jsonPrimitive.content)
            val stored = itemPort.getItemById("budget-doc")
            assertEquals(ChatId("chat-1"), stored?.provenance?.chatId)
            assertEquals(MessageId("msg-attach"), stored?.provenance?.messageId)
        }

    @Test
    fun attach_fallsBackToExtractorForKeptFileText() =
        runTest {
            itemPort.seed(
                document(
                    id = "report-doc",
                    title = "Annual Report",
                    modifiedAt = 100L,
                    localUri = "file:///files/report.pdf",
                    mimeType = "application/pdf",
                ),
            )
            extractor.extractedByCall[FakeCloudDocumentExtractor.ExtractCall("file:///files/report.pdf", "application/pdf")] =
                FileAttachmentMetadata(name = "report.pdf", mimeType = "application/pdf", content = "Extracted report body.")

            val result =
                executor.execute(
                    request(
                        toolName = ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name,
                        argumentsJson = """{"item_id":"report-doc"}""",
                    ),
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertEquals("Extracted report body.", json.getValue("text").jsonPrimitive.content)
        }

    @Test
    fun attach_unknownItemReportsNotFound() =
        runTest {
            val result =
                executor.execute(
                    request(
                        toolName = ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name,
                        argumentsJson = """{"item_id":"missing"}""",
                    ),
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertEquals(false, json.getValue("attached").jsonPrimitive.boolean)
            assertEquals("not_found", json.getValue("error").jsonPrimitive.content)
        }

    @Test
    fun search_emptyArgsReturnInvalidArguments() =
        runTest {
            val result = executor.execute(request(toolName = ToolDefinition.SEARCH_LIBRARY.name, argumentsJson = "{}"))
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertEquals("invalid_arguments", json.getValue("error").jsonPrimitive.content)
        }

    @Test
    fun search_wrongPresetTypeReturnsInvalidArguments() =
        runTest {
            val result =
                executor.execute(
                    request(
                        toolName = ToolDefinition.SEARCH_LIBRARY.name,
                        argumentsJson = """{"query":"budget"}""",
                        parameters = com.browntowndev.enclave.domain.model.inference.WebSearchParams(query = "budget"),
                    ),
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertEquals("invalid_arguments", json.getValue("error").jsonPrimitive.content)
        }

    @Test
    fun search_zeroHitCarriesBrowseGuidance() =
        runTest {
            itemPort.seed(document(id = "budget-doc", title = "Household Budget Plan", modifiedAt = 100L))

            val result =
                executor.execute(request(toolName = ToolDefinition.SEARCH_LIBRARY.name, argumentsJson = """{"query":"zzznomatch"}"""))
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertEquals(0, json.getValue("candidates").jsonArray.size)
            assertTrue(json.getValue("guidance").jsonPrimitive.content.contains("list_library_documents"))
        }

    @Test
    fun attach_blankItemIdReportsNotFound() =
        runTest {
            val result =
                executor.execute(
                    request(
                        toolName = ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name,
                        argumentsJson = """{"item_id":""}""",
                    ),
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertEquals(false, json.getValue("attached").jsonPrimitive.boolean)
            assertEquals("not_found", json.getValue("error").jsonPrimitive.content)
        }

    @Test
    fun attach_nullChatReportsNoChat() =
        runTest {
            itemPort.seed(document(id = "budget-doc", title = "Household Budget Plan", modifiedAt = 100L))

            val result =
                executor.execute(
                    request(
                        toolName = ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name,
                        argumentsJson = """{"item_id":"budget-doc"}""",
                        chatId = null,
                    ),
                )
            val json = Json.parseToJsonElement(result.resultJson).jsonObject

            assertEquals(false, json.getValue("attached").jsonPrimitive.boolean)
            assertEquals("no_chat", json.getValue("error").jsonPrimitive.content)
        }

    private fun request(
        toolName: String,
        argumentsJson: String,
        assistantMessageId: MessageId? = null,
        chatId: ChatId? = ChatId("chat-1"),
        parameters: com.browntowndev.enclave.domain.model.inference.ToolParameters? = null,
    ): ToolCallRequest =
        ToolCallRequest(
            toolName = toolName,
            argumentsJson = argumentsJson,
            provider = "test",
            modelType = ModelType.DEFAULT,
            chatId = chatId,
            assistantMessageId = assistantMessageId,
            parameters = parameters,
        )

    private fun document(
        id: String,
        title: String,
        modifiedAt: Long,
        extractedText: String? = null,
        localUri: String = "",
        mimeType: String = "text/html",
    ): LibraryItem =
        LibraryItem(
            id = id,
            title = title,
            mimeType = mimeType,
            segment = LibrarySegment.DOCUMENTS,
            createdAt = modifiedAt,
            modifiedAt = modifiedAt,
            provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC),
            localUri = localUri,
            extractedText = extractedText,
        )
}
