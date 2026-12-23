package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.core.infrastructure.inference.openai.PreRetrievalContextSidecar
import com.browntowndev.enclave.core.infrastructure.inference.wire.AgentLoopRowKind
import com.browntowndev.enclave.core.infrastructure.inference.wire.COMPACT_SUMMARY_WIRE_LABEL
import com.browntowndev.enclave.core.infrastructure.inference.wire.classify
import com.browntowndev.enclave.core.infrastructure.inference.wire.lastNonToolResultUserIndex
import com.openai.models.chat.completions.ChatCompletionMessageParam
import com.openai.models.chat.completions.ChatCompletionSystemMessageParam

/** One mapped row: wire param (null when dropped) plus assistant tool-call ids to track. */
private data class MappedRowParam(
    val param: ChatCompletionMessageParam?,
    val keptToolCallIds: List<String>,
)

/** Chat-completions body mapped from the session, with its session-to-mapped index. */
internal data class MappedSessionBody(
    val params: List<ChatCompletionMessageParam>,
    val sessionIndexToMappedIndex: IntArray,
)

/** Both wire bodies mapped from one session: Chat Completions params and Responses segments. */
internal data class MappedSessionBodies(
    val requestModelId: String,
    val useExplicitCacheControl: Boolean,
    val chatBody: MappedSessionBody,
    val responseBody: AgentLoopOpenAiResponseMapper.MappedResponseSessionBody,
)

/** Whether the stable system prompt was prepended, and the message to prepend when it was. */
internal data class StableSystemPrepend(
    val prepended: Boolean,
    val message: ChatCompletionMessageParam?,
)

/**
 * Maps the agent-loop transcript into both OpenAI wire bodies (Chat Completions params and
 * Responses segments), applying image capping/attachment and prompt-cache control placement.
 */
internal class OpenAiWireSessionMapper(
    private val host: OpenAiWireMappingHost,
) {
    private val modelId get() = host.modelId
    private val loggingPort get() = host.loggingPort
    private val tag get() = host.tag
    private val maxImages get() = host.maxImages
    private val decryptBytes get() = host.decryptBytes
    private val wireMapper get() = host.wireMapper

    /** Session mapping: transcript rows to chat-completions params and Responses segments. */
    fun map(
        sessionMessages: List<AgentLoopMessage>,
        options: GenerationOptions,
    ): MappedSessionBodies {
        val lastUserIndex = sessionMessages.lastNonToolResultUserIndex()
        val imageUris = options.imageUris.take(maxImages)
        val requestModelId = options.modelId ?: modelId
        val useExplicitCacheControl = host.supportsExplicitCacheControl(requestModelId)
        val cacheControlIndex =
            if (useExplicitCacheControl) {
                sessionMessages.dropLast(1).indexOfLast { it.role == Role.USER }.takeIf { it >= 0 }
            } else {
                null
            }
        val mappedSession =
            sessionMessages.toMappedSessionBody(
                imageUris = imageUris,
                imageTargetIndex = lastUserIndex,
                cacheControlIndex = cacheControlIndex,
                useExplicitCacheControl = useExplicitCacheControl,
                requestModelId = requestModelId,
                options = options,
            )
        val mappedResponseSession =
            AgentLoopOpenAiResponseMapper.mapSession(
                sessionMessages = sessionMessages,
                imageUris = imageUris,
                imageTargetIndex = lastUserIndex,
                loggingPort = loggingPort,
                tag = tag,
                modelId = requestModelId,
                decryptBytes = decryptBytes,
            )
        return MappedSessionBodies(
            requestModelId = requestModelId,
            useExplicitCacheControl = useExplicitCacheControl,
            chatBody = mappedSession,
            responseBody = mappedResponseSession,
        )
    }

    /** The stable system prompt is prepended only when no stable system row is already mapped. */
    fun stableSystemPrepend(
        systemPrompt: String,
        mapped: MappedSessionBodies,
    ): StableSystemPrepend {
        val prepended =
            systemPrompt.isNotBlank() &&
                mapped.chatBody.params.none { it.isStableSessionSystemMessage() }
        val message =
            if (prepended) {
                ChatCompletionMessageParam.ofSystem(
                    buildSystemPromptMessage(
                        content = systemPrompt,
                        useCacheControl = mapped.useExplicitCacheControl,
                    ),
                )
            } else {
                null
            }
        return StableSystemPrepend(prepended = prepended, message = message)
    }

    private fun buildSystemPromptMessage(
        content: String,
        useCacheControl: Boolean,
    ): ChatCompletionSystemMessageParam =
        if (useCacheControl) {
            ChatCompletionSystemMessageParam
                .builder()
                .contentOfArrayOfContentParts(
                    listOf(OpenRouterPromptCacheSupport.cachedSystemTextPart(content)),
                ).build()
        } else {
            ChatCompletionSystemMessageParam.builder().content(content).build()
        }

    private fun List<AgentLoopMessage>.toMappedSessionBody(
        imageUris: List<String>,
        imageTargetIndex: Int,
        cacheControlIndex: Int?,
        useExplicitCacheControl: Boolean,
        requestModelId: String,
        options: GenerationOptions,
    ): MappedSessionBody {
        val sessionIndexToMappedIndex = IntArray(size) { -1 }
        val pendingToolCallIds = mutableSetOf<String>()
        val params = mutableListOf<ChatCompletionMessageParam>()
        forEachIndexed { index, message ->
            val attachImages = index == imageTargetIndex && imageUris.isNotEmpty()
            val useCacheControl =
                useCacheControlForRow(
                    index = index,
                    message = message,
                    cacheControlIndex = cacheControlIndex,
                    attachImages = attachImages,
                    useExplicitCacheControl = useExplicitCacheControl,
                )
            val imageUrisForRow = if (attachImages) imageUris else emptyList()
            val kind = message.classify(attachImages = attachImages, pendingToolCallIds = pendingToolCallIds)
            val mapped =
                mapRowParam(
                    kind = kind,
                    message = message,
                    imageUrisForRow = imageUrisForRow,
                    useCacheControl = useCacheControl,
                    requestModelId = requestModelId,
                    options = options,
                )
            val mappedParam = mapped.param
            if (mappedParam != null) {
                sessionIndexToMappedIndex[index] = params.size
                pendingToolCallIds.addAll(mapped.keptToolCallIds)
                params.add(mappedParam)
            }
        }
        return MappedSessionBody(
            params = params,
            sessionIndexToMappedIndex = sessionIndexToMappedIndex,
        )
    }

    /**
     * True for real transcript system rows, not volatile sidecars or engine-internal system rows
     * (budget, compaction summary) that must not suppress the stable system prompt prepend.
     */
    private fun useCacheControlForRow(
        index: Int,
        message: AgentLoopMessage,
        cacheControlIndex: Int?,
        attachImages: Boolean,
        useExplicitCacheControl: Boolean,
    ): Boolean {
        val isCacheControlRow = index == cacheControlIndex && !attachImages
        val isStableSystemRow =
            useExplicitCacheControl && message.role == Role.SYSTEM && !message.isVolatileOrEngineSystemMessage()
        return isCacheControlRow || isStableSystemRow
    }

    private fun mapRowParam(
        kind: AgentLoopRowKind?,
        message: AgentLoopMessage,
        imageUrisForRow: List<String>,
        useCacheControl: Boolean,
        requestModelId: String,
        options: GenerationOptions,
    ): MappedRowParam =
        when (kind) {
            is AgentLoopRowKind.SystemPrompt ->
                MappedRowParam(
                    param = wireMapper.systemPrompt(kind.content, useCacheControl),
                    keptToolCallIds = emptyList(),
                )
            is AgentLoopRowKind.UserText ->
                MappedRowParam(
                    param = wireMapper.userText(kind.content, imageUrisForRow, useCacheControl),
                    keptToolCallIds = emptyList(),
                )
            is AgentLoopRowKind.EngineInternal ->
                MappedRowParam(
                    param = kind.wireText.takeIf { it.isNotBlank() }?.let(wireMapper::engineInternal),
                    keptToolCallIds = emptyList(),
                )
            is AgentLoopRowKind.CompactSummary ->
                MappedRowParam(
                    param = wireMapper.compactSummary(kind.content, useCacheControl),
                    keptToolCallIds = emptyList(),
                )
            is AgentLoopRowKind.ToolResult ->
                MappedRowParam(
                    param = wireMapper.toolResult(kind.toolCallId, kind.content, kind.isOrphan, useCacheControl),
                    keptToolCallIds = emptyList(),
                )
            is AgentLoopRowKind.AssistantText ->
                wireMapper.assistantText(
                    content = kind.content,
                    toolCalls = kind.toolCalls,
                    reasoningContent = kind.reasoningContent,
                    useCacheControl = useCacheControl,
                    requestModelId = requestModelId,
                    options = options,
                    messageId = message.id,
                )?.let { mapped ->
                    MappedRowParam(param = mapped.param, keptToolCallIds = mapped.toolCallIds)
                } ?: MappedRowParam(param = null, keptToolCallIds = emptyList())
            null -> MappedRowParam(param = null, keptToolCallIds = emptyList())
        }

    private fun ChatCompletionMessageParam.isStableSessionSystemMessage(): Boolean = isSystem() && !isVolatileOrEngineSystemMessage()

    private fun ChatCompletionMessageParam.isVolatileOrEngineSystemMessage(): Boolean {
        if (!isSystem()) return false
        return isVolatileOrEngineSystemText(asSystem().systemContentText())
    }

    private fun AgentLoopMessage.isVolatileOrEngineSystemMessage(): Boolean {
        if (role != Role.SYSTEM) return false
        return isVolatileOrEngineSystemText(content)
    }

    /**
     * Shared volatility predicate over system-message text, whatever shape produced it.
     * formatForProviderWire collapses _agent payloads to ""; a real stable session
     * system message is never blank. Treat blank as volatile so it cannot suppress
     * the stable system-prompt prepend (which would drop the system message off the
     * wire and break prefix-based prompt caching on tool-result sub-turns).
     */
    private fun isVolatileOrEngineSystemText(text: String): Boolean =
        text.isBlank() ||
            PreRetrievalContextSidecar.isSidecarText(text) ||
            text.startsWith("State ledger JSON:") ||
            text.startsWith("Tool context index JSON:") ||
            text.startsWith("File context index JSON:") ||
            EngineInternalMessageMapper.isEngineInternalWireText(text) ||
            text.startsWith(COMPACT_SUMMARY_WIRE_LABEL)

    /**
     * Text of a system message in either wire shape: plain text, or the array of
     * content parts built when explicit cache control is enabled for the model.
     */
    private fun ChatCompletionSystemMessageParam.systemContentText(): String {
        val content = contentOrThrow()
        return when {
            content.isText() -> content.asText()
            content.isArrayOfContentParts() ->
                content.asArrayOfContentParts().joinToString("") { part -> part.textOrThrow() }
            else -> ""
        }
    }
}
