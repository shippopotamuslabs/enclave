package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.ChatMessage as DomainChatMessage
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Message as LiteRtMessage
import com.google.ai.edge.litertlm.SamplerConfig as LiteRtSamplerConfig

/** System prompt + history for conversation-config building (ENC-936 grouping). */
internal data class ConversationPromptInputs(
    val systemPrompt: String,
    val history: List<DomainChatMessage>,
)

/** Sampler config + NPU gate for conversation-config building (ENC-936 grouping). */
internal data class ConversationSamplerInputs(
    val samplerConfig: com.browntowndev.enclave.domain.model.inference.SamplerConfig,
    val activeBackendIsNpu: Boolean,
)

internal object ConversationHistoryHandler {
    private const val TAG = "ConversationManagerPort"

    fun applyHistoryUpdate(
        cache: ConversationSignatureCache,
        messages: List<ChatMessage>,
        loggingPort: LoggingPort,
        closeConversation: () -> Unit,
    ) {
        val isContinuation =
            messages == cache.history ||
                (
                    messages.size >= cache.history.size &&
                        messages.take(cache.history.size) == cache.history
                )
        val resetsNativeContextToEmpty = messages.isEmpty() && cache.history.isEmpty() && cache.conversation != null

        when {
            resetsNativeContextToEmpty -> {
                loggingPort.debug(
                    TAG,
                    "Empty rehydrated history requires native conversation reset. " +
                        "(oldSize=${cache.history.size}, newSize=${messages.size})",
                )
                closeConversation()
            }
            !isContinuation && cache.conversation != null -> {
                loggingPort.debug(
                    TAG,
                    "History discontinuity detected. Recreating conversation. (oldSize=${cache.history.size}, newSize=${messages.size})",
                )
                closeConversation()
            }
            isContinuation -> {
                loggingPort.debug(
                    TAG,
                    "History is a continuation. Reusing conversation. (oldSize=${cache.history.size}, newSize=${messages.size})",
                )
            }
        }

        cache.history = messages.toList()
    }

    fun toInitialMessages(history: List<DomainChatMessage>): List<LiteRtMessage> =
        history.map { domainMsg ->
            when (domainMsg.role) {
                Role.USER -> LiteRtMessage.user(domainMsg.content)
                Role.ASSISTANT -> LiteRtMessage.model(domainMsg.content)
                Role.SYSTEM -> LiteRtMessage.system(domainMsg.content)
            }
        }
}

@Suppress("UnusedParameter")
internal fun buildConversationConfig(
    @Suppress("UNUSED_PARAMETER") signature: ConversationSignature,
    prompt: ConversationPromptInputs,
    sampler: ConversationSamplerInputs,
    toolContext: LiteRtToolContext,
    activeToolNames: List<String>,
): ConversationConfig =
    ConversationConfig(
        systemInstruction = Contents.of(prompt.systemPrompt),
        initialMessages = ConversationHistoryHandler.toInitialMessages(prompt.history),
        samplerConfig =
            if (sampler.activeBackendIsNpu) {
                null
            } else {
                LiteRtSamplerConfig(
                    temperature = sampler.samplerConfig.temperature,
                    topP = sampler.samplerConfig.topP,
                    topK = sampler.samplerConfig.topK,
                )
            },
        automaticToolCalling = true,
        tools = LiteRtNativeToolsets.buildToolProviders(activeToolNames, toolContext),
    )

internal data class LiteRtTurnSnapshot(
    val requestId: Int,
    val systemPrompt: String,
    val contextWindow: Int,
    val history: List<DomainChatMessage>,
    val modelPath: String?,
    val latestAssistantMessageId: MessageId?,
    val toolCatalog: List<ToolCatalogEntry>,
    val toolSearchIndex: ToolSearchIndexSnapshot?,
    val toolCallStrategy: ToolCallStrategy,
    val transientToolResultTokens: Int,
)

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class LiteRtToolContext(
    val modelType: com.browntowndev.enclave.domain.model.inference.ModelType,
    val modelId: String? = null,
    val chatId: com.browntowndev.enclave.domain.model.chat.ChatId?,
    val userMessageId: com.browntowndev.enclave.domain.model.chat.MessageId?,
    val toolLoop: LiteRtToolCallLoop,
    val turn: LiteRtTurnSnapshot,
    val toolArgumentsCodecPort: com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort,
) {
    val turnTransientToolResultTokens =
        java.util.concurrent.atomic.AtomicInteger(turn.transientToolResultTokens)
}
