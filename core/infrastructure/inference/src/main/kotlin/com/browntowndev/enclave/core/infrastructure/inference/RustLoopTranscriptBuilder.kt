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
 * conversation-history state and passes the shared list in.
 */
internal class RustLoopTranscriptBuilder(
    private val committedInferenceTranscripts: CommittedInferenceTranscriptPort,
    private val conversationHistory: MutableList<ChatMessage>,
) {
    fun buildHistory(chatId: ChatId?): List<ChatMessage> =
        chatId
            ?.let(committedInferenceTranscripts::get)
            ?.takeIf { it.isNotEmpty() }
            ?: conversationHistory.toList()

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

    private fun AgentModelTurnResult.toAssistantChatMessageOrNull(): ChatMessage? {
        val assistantContent = assistantText.orEmpty()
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
                                },
                            )
                        }
                    },
                )
            }
        }.toString()
    }

    private fun AgentLoopMessage.toChatMessage(): ChatMessage =
        ChatMessage(
            role = role,
            content = content,
            metadataJson = metadataJson,
        )
}
