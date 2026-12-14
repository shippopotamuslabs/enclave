@file:Suppress(
    "MaxLineLength",
    "MagicNumber",
    "UnusedPrivateProperty",
    "UnusedParameter",
    "TooManyFunctions",
    "ComplexCondition",
    "LargeClass",
    "CyclomaticComplexMethod",
    "SwallowedException",
    "InstanceOfCheckForException",
    "ThrowsCount",
    "NestedBlockDepth",
    "ReturnCount",
    "LoopWithTooManyJumpStatements",
    "FunctionNaming",
    "LongMethod",
    "MatchingDeclarationName",
    "UnusedPrivateMember",
    "LongParameterList",
)

package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodec
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.GetMessageContextParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class ContextMessageResult(
    val message_id: String,
    val role: String,
    val content: String,
    val created_at: Long?,
    val is_anchor: Boolean,
)

@Serializable
private data class GetContextResult(
    val anchor_message_id: String,
    val chat_id: String,
    val total_context_messages: Int,
    val messages: List<ContextMessageResult>,
)

@Serializable
private data class GetContextError(
    val anchor_message_id: String,
    val error: String,
    val messages: List<ContextMessageResult> = emptyList(),
)

@Singleton
open class GetMessageContextToolExecutor
    @Inject
    constructor(
        private val loggingPort: LoggingPort,
        private val messageRepository: MessagePort,
    ) : ToolExecutorPort {
        companion object {
            private const val TAG = "GetMessageContextTool"
            private const val MAX_BEFORE_AFTER = 20
            private const val MAX_CONTENT_LENGTH = 500
        }

        open override suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
            require(request.toolName == ToolDefinition.GET_MESSAGE_CONTEXT.name) {
                "Unsupported tool: ${request.toolName}"
            }
            return try {
                executeInternal(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.error(
                    TAG,
                    "get_message_context FAILED provider=${request.provider} " +
                        "modelType=${request.modelType} arguments=${request.argumentsJson} " +
                        "error=${e.message}",
                    e,
                )
                throw e
            }
        }

        private suspend fun executeInternal(request: ToolCallRequest): ToolExecutionResult {
            val params = ToolArgumentsCodec.decode(request) as GetMessageContextParams
            val messageId = params.message_id
            val before = params.before.coerceIn(0, MAX_BEFORE_AFTER)
            val after = params.after.coerceIn(0, MAX_BEFORE_AFTER)

            loggingPort.info(
                TAG,
                "Executing get_message_context provider=${request.provider} " +
                    "modelType=${request.modelType} messageId=$messageId " +
                    "before=$before after=$after",
            )

            // First find the anchor message to get its chat ID and timestamp
            val anchorMessage = messageRepository.getMessageById(MessageId(messageId))
            if (anchorMessage == null) {
                loggingPort.warning(TAG, "get_message_context anchor message not found messageId=$messageId")
                return ToolExecutionResult(
                    toolName = request.toolName,
                    resultJson = buildErrorResponse(messageId, "Message not found"),
                )
            }

            val timestamp = anchorMessage.createdAt
            if (timestamp == null) {
                loggingPort.warning(TAG, "get_message_context anchor message has no timestamp messageId=$messageId")
                return ToolExecutionResult(
                    toolName = request.toolName,
                    resultJson = buildErrorResponse(messageId, "Message has no timestamp"),
                )
            }

            // Get surrounding context — anchor message comes from DB and always has a chatId
            val contextMessages =
                messageRepository.getMessagesAround(
                    chatId =
                        anchorMessage.chatId
                            ?: return ToolExecutionResult(
                                toolName = request.toolName,
                                resultJson = buildErrorResponse(messageId, "Message has no chat ID"),
                            ),
                    timestamp = timestamp,
                    before = before,
                    after = after,
                )

            val resultJson = buildContextResultJson(messageId, anchorMessage, contextMessages)

            loggingPort.info(
                TAG,
                "get_message_context complete provider=${request.provider} " +
                    "modelType=${request.modelType} messageId=$messageId " +
                    "returned=${contextMessages.size}",
            )

            return ToolExecutionResult(
                toolName = request.toolName,
                resultJson = resultJson,
            )
        }

        private fun buildContextResultJson(
            messageId: String,
            anchorMessage: com.browntowndev.enclave.domain.model.chat.Message,
            contextMessages: List<com.browntowndev.enclave.domain.model.chat.Message>,
        ): String {
            // Build a combined list and sort chronologically.
            // The contextMessages usually includes the anchor message if implemented that way,
            // but let's be safe and distinctBy id.
            val allMessages =
                (contextMessages + anchorMessage)
                    .distinctBy { it.id }
                    .sortedBy { it.createdAt ?: 0L }

            val mappedMessages =
                allMessages.map { message ->
                    val contentText = message.content.text
                    val truncatedContent =
                        if (contentText.length > MAX_CONTENT_LENGTH) {
                            contentText.take(MAX_CONTENT_LENGTH) + "..."
                        } else {
                            contentText
                        }
                    ContextMessageResult(
                        message_id = message.id.value,
                        role = message.role.name,
                        content = truncatedContent,
                        created_at = message.createdAt,
                        is_anchor = message.id.value == messageId,
                    )
                }

            return Json.encodeToString(
                GetContextResult(
                    anchor_message_id = messageId,
                    chat_id = anchorMessage.chatId?.value ?: "",
                    total_context_messages = mappedMessages.size,
                    messages = mappedMessages,
                ),
            )
        }

        private fun buildErrorResponse(
            messageId: String,
            error: String,
        ): String =
            Json.encodeToString(
                GetContextError(
                    anchor_message_id = messageId,
                    error = error,
                ),
            )
    }
