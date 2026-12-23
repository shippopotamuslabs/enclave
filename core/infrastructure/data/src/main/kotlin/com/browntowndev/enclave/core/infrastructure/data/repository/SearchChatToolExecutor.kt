package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.SearchChatParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class SearchChatMessageResult(
    val id: String,
    val role: String,
    val content: String,
    val created_at: Long?,
)

@Serializable
private data class SearchChatResult(
    val chat_id: String,
    val query: String,
    val total_results: Int,
    val returned_results: Int,
    val messages: List<SearchChatMessageResult>,
)

@Singleton
open class SearchChatToolExecutor
    @Inject
    constructor(
        private val loggingPort: LoggingPort,
        private val messageRepository: MessagePort,
        private val embeddingEngine: EmbeddingEnginePort,
    ) : ToolExecutorPort {
        companion object {
            private const val TAG = "SearchChatTool"
            private const val MAX_RESULTS = 20
            private const val MAX_CONTENT_LENGTH = 500
        }

        open override suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
            require(request.toolName == ToolDefinition.SEARCH_CHAT.name) {
                "Unsupported tool: ${request.toolName}"
            }
            return try {
                executeInternal(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.error(
                    TAG,
                    "search_chat FAILED provider=${request.provider} " +
                        "modelType=${request.modelType} argsChars=${request.argumentsJson.length} " +
                        "error=${
                            com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
                                .scrub(e.message)
                                .orEmpty()
                        }",
                    e,
                )
                throw e
            }
        }

        private suspend fun executeInternal(request: ToolCallRequest): ToolExecutionResult {
            val params = ToolArgumentsCodec.decode(request) as SearchChatParams
            val chatId = params.chat_id
            val query = params.query

            loggingPort.info(
                TAG,
                "Executing search_chat provider=${request.provider} modelType=${request.modelType} " +
                    "chatId=$chatId queryChars=${query.length}",
            )

            val queryVector = embeddingEngine.getEmbedding(query)
            val messages = messageRepository.searchMessagesInChat(ChatId(chatId), queryVector)

            val resultJson = buildSearchChatResultJson(chatId, query, messages)

            loggingPort.info(
                TAG,
                "search_chat complete provider=${request.provider} " +
                    "modelType=${request.modelType} chatId=$chatId " +
                    "queryChars=${query.length} results=${messages.size}",
            )

            return ToolExecutionResult(
                toolName = request.toolName,
                resultJson = resultJson,
            )
        }

        private fun buildSearchChatResultJson(
            chatId: String,
            query: String,
            messages: List<com.browntowndev.enclave.domain.model.chat.Message>,
        ): String {
            val mappedMessages =
                messages.take(MAX_RESULTS).map { message ->
                    val contentText = message.content.text
                    val truncatedContent =
                        if (contentText.length > MAX_CONTENT_LENGTH) {
                            contentText.take(MAX_CONTENT_LENGTH) + "..."
                        } else {
                            contentText
                        }
                    SearchChatMessageResult(
                        id = message.id.value,
                        role = message.role.name,
                        content = truncatedContent,
                        created_at = message.createdAt,
                    )
                }

            return Json.encodeToString(
                SearchChatResult(
                    chat_id = chatId,
                    query = query,
                    total_results = messages.size,
                    returned_results = minOf(messages.size, MAX_RESULTS),
                    messages = mappedMessages,
                ),
            )
        }
    }
