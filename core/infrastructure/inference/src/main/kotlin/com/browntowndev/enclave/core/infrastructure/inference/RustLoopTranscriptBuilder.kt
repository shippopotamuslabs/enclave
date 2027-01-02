package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.CommittedInferenceTranscriptPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Builds the committed provider transcript for [RustLoopInferenceService]:
 * the history read-back, the per-turn provider transcript, and the fallback
 * transcript used when a turn produced no provider transcript. Extracted
 * verbatim from RustLoopInferenceService (ENC-795); the service owns the
 * conversation-history state and passes a snapshot of it in.
 */
internal class RustLoopTranscriptBuilder(
    private val committedInferenceTranscripts: CommittedInferenceTranscriptPort,
) {
    fun buildHistory(
        chatId: ChatId?,
        fallbackHistory: List<ChatMessage>,
    ): List<ChatMessage> =
        chatId
            ?.let(committedInferenceTranscripts::get)
            ?.takeIf { it.isNotEmpty() }
            ?: fallbackHistory

    fun buildProviderTranscript(
        sessionMessages: List<AgentLoopMessage>,
        result: AgentModelTurnResult,
    ): List<ChatMessage> =
        buildList {
            sessionMessages.forEach { message ->
                if (!message.isEngineInternalSidecar()) {
                    add(message.toChatMessage())
                }
            }
            // ENC-1236: a provider-folded mid-turn exchange (llama steer:
            // partial assistant + envelope user) belongs in the committed
            // transcript between the session prefix and the final reply, so
            // the next turn's history (built from this transcript) carries
            // the envelope exactly once. Cloud folds already arrive inside
            // sessionMessages and report no midTurnMessages.
            result.midTurnMessages.forEach { message ->
                if (!message.isEngineInternalSidecar()) {
                    add(message.toChatMessage())
                }
            }
            result.toAssistantChatMessageOrNull()?.let(::add)
        }

    private fun AgentLoopMessage.isEngineInternalSidecar(): Boolean =
        EngineInternalMessageMapper.isExcludedFromCommittedProviderTranscript(this)

    fun buildFallbackTranscript(
        userContent: String,
        assistantContent: String,
    ): List<ChatMessage> =
        buildList {
            add(ChatMessage(Role.USER, userContent))
            assistantContent.takeIf { it.isNotBlank() }?.let { text ->
                add(ChatMessage(Role.ASSISTANT, text))
            }
        }

    /**
     * Final-reply text for the transcript. When the provider folded a partial
     * assistant slice mid-turn, it states that exact prefix in
     * [AgentModelTurnResult.foldedPartialText] and [AgentModelTurnResult.assistantText]
     * is the concatenation partial+remainder; the transcript final message
     * carries only the remainder — the partial already sits in its own slot
     * via midTurnMessages. The startsWith guard keeps a mismatched producer
     * claim from corrupting the text; there is no shape inference fallback.
     */
    private fun AgentModelTurnResult.transcriptAssistantContent(): String {
        val fullText = assistantText.orEmpty()
        val partial = foldedPartialText.orEmpty()
        return if (partial.isNotEmpty() && fullText.startsWith(partial)) {
            fullText.removePrefix(partial)
        } else {
            fullText
        }
    }

    private fun AgentModelTurnResult.toAssistantChatMessageOrNull(): ChatMessage? {
        val assistantContent = transcriptAssistantContent()
        if (assistantContent.isBlank() && toolCalls.isEmpty() && providerReasoningContent.isNullOrBlank()) {
            return null
        }
        return ChatMessage(
            role = Role.ASSISTANT,
            content = assistantContent,
            metadataJson = buildAssistantMetadataJson(this),
        )
    }

    private fun buildAssistantMetadataJson(result: AgentModelTurnResult): String {
        val hasProviderReasoning = !result.providerReasoningContent.isNullOrBlank()
        if (!hasProviderReasoning && result.toolCalls.isEmpty()) {
            return "null"
        }
        return buildJsonObject {
            result.providerReasoningContent?.takeIf { it.isNotBlank() }?.let { reasoningContent ->
                put(
                    "provider_reasoning",
                    buildJsonObject {
                        put("reasoning_content", reasoningContent)
                    },
                )
            }
            if (result.toolCalls.isNotEmpty()) {
                put(
                    "raw_tool_calls",
                    buildJsonArray {
                        result.toolCalls.forEach { call ->
                            add(
                                buildJsonObject {
                                    call.id?.let { put("id", it) }
                                    put("name", call.name)
                                    put("arguments_json", call.argumentsJson)
                                    call.thoughtSignature?.takeIf { it.isNotBlank() }?.let { put("thought_signature", it) }
                                },
                            )
                        }
                    },
                )
            }
        }.toString()
    }
}

internal fun AgentLoopMessage.toChatMessage(): ChatMessage =
    ChatMessage(
        role = role,
        content = content,
        metadataJson = metadataJson,
    )
