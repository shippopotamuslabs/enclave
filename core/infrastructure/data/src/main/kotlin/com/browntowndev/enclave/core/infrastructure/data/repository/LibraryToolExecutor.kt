package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.usecase.library.AttachLibraryDocumentUseCase
import com.browntowndev.enclave.application.usecase.library.ListRecentLibraryDocumentsUseCase
import com.browntowndev.enclave.application.usecase.library.SearchLibraryItemsUseCase
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.domain.model.inference.AttachLibraryDocumentParams
import com.browntowndev.enclave.domain.model.inference.ListLibraryDocumentsParams
import com.browntowndev.enclave.domain.model.inference.SearchLibraryParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.inference.ToolParameters
import com.browntowndev.enclave.domain.model.library.LibraryItem
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Executor for the Library document tools (ENC-1093): search, list, and
 * attach saved documents. Argument decoding happens at this infrastructure
 * boundary through a safe cast, so malformed or preset-mismatched
 * arguments return error JSON instead of throwing. Ranking, attachment,
 * and text resolution live in the application use cases.
 */
@Singleton
open class LibraryToolExecutor
    @Inject
    constructor(
        private val searchLibraryItems: SearchLibraryItemsUseCase,
        private val listRecentLibraryDocuments: ListRecentLibraryDocumentsUseCase,
        private val attachLibraryDocument: AttachLibraryDocumentUseCase,
    ) : ToolExecutorPort {
        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
            val resultJson =
                when (request.toolName) {
                    ToolDefinition.SEARCH_LIBRARY.name -> executeSearch(request)
                    ToolDefinition.LIST_LIBRARY_DOCUMENTS.name -> executeList(request)
                    ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name -> executeAttach(request)
                    else -> throw IllegalArgumentException("Unsupported tool: ${request.toolName}")
                }
            return ToolExecutionResult(toolName = request.toolName, resultJson = resultJson)
        }

        private suspend fun executeSearch(request: ToolCallRequest): String {
            val params = decodeOrNull<SearchLibraryParams>(request) ?: return invalidArgumentsJson(request.toolName)
            val outcome = searchLibraryItems(query = params.query, limit = params.limit)
            return buildJsonObject {
                put("query", outcome.query)
                putJsonArray("candidates") {
                    outcome.candidates.forEach { candidate ->
                        add(
                            buildJsonObject {
                                put("item_id", candidate.item.id)
                                put("title", candidate.item.title)
                                put("score", candidate.score)
                                put("modified_at", candidate.item.modifiedAt)
                            },
                        )
                    }
                }
                put("ambiguous", outcome.ambiguous)
                outcome.guidance?.let { put("guidance", it) }
            }.toString()
        }

        private suspend fun executeList(request: ToolCallRequest): String {
            val params = decodeOrNull<ListLibraryDocumentsParams>(request) ?: return invalidArgumentsJson(request.toolName)
            val documents = listRecentLibraryDocuments(limit = params.limit)
            return buildJsonObject {
                putJsonArray("documents") {
                    documents.forEach { item -> add(documentSummaryJson(item)) }
                }
            }.toString()
        }

        private suspend fun executeAttach(request: ToolCallRequest): String {
            val params = decodeOrNull<AttachLibraryDocumentParams>(request) ?: return invalidArgumentsJson(request.toolName)
            if (request.chatId == null) return noChatJson()
            val outcome =
                attachLibraryDocument(
                    itemId = params.item_id,
                    chatId = request.chatId,
                    messageId = request.assistantMessageId ?: request.userMessageId,
                )
            return if (outcome == null) {
                buildJsonObject {
                    put("attached", false)
                    put("error", "not_found")
                    put("message", "No Library document with that item id. Search or list documents first.")
                }.toString()
            } else {
                buildJsonObject {
                    put("attached", true)
                    put("item_id", outcome.item.id)
                    put("title", outcome.item.title)
                    put("guidance", "Name the document for the user: Updating: ${outcome.item.title}")
                    put("text", outcome.text)
                }.toString()
            }
        }

        private inline fun <reified T : ToolParameters> decodeOrNull(request: ToolCallRequest): T? =
            runCatching { ToolArgumentsCodec.decode(request) as? T }.getOrNull()

        private fun invalidArgumentsJson(toolName: String): String =
            buildJsonObject {
                put("error", "invalid_arguments")
                put("message", "Arguments for $toolName could not be decoded. Check the required fields.")
            }.toString()

        private fun noChatJson(): String =
            buildJsonObject {
                put("attached", false)
                put("error", "no_chat")
                put("message", "No chat is attached to this call, so the document was not attached.")
            }.toString()

        private fun documentSummaryJson(item: LibraryItem) =
            buildJsonObject {
                put("item_id", item.id)
                put("title", item.title)
                put("modified_at", item.modifiedAt)
            }
    }
