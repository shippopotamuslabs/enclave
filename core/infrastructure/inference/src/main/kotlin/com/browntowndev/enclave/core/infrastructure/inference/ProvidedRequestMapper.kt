package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Chat-Completions request-body building for Provided inference (ENC-1148),
 * extracted from [ProvidedInferenceServiceImpl] following the per-provider
 * request-mapper pattern: the wire shape lives here, the service only
 * orchestrates transport.
 */
/** Messages/system/sidecars threaded through provided request building (ENC-936 grouping). */
internal data class ProvidedPromptInputs(
    val sessionMessages: List<AgentLoopMessage>,
    val systemPrompt: String,
    val contextSidecars: String?,
)

internal object ProvidedRequestMapper {
    fun buildRequestBody(
        catalogModelId: String,
        promptInputs: ProvidedPromptInputs,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        options: GenerationOptions,
    ): JsonObject =
        buildJsonObject {
            put("model", catalogModelId)
            put("stream", true)
            put(
                "messages",
                buildMessagesArray(
                    sessionMessages = promptInputs.sessionMessages,
                    systemPrompt = promptInputs.systemPrompt,
                    contextSidecars = promptInputs.contextSidecars,
                    options = options,
                ),
            )
            if (allowToolCall && availableTools.isNotEmpty()) {
                put("tools", buildToolsArray(availableTools))
                put("tool_choice", "auto")
            }
            putSamplingOptions(options)
        }

    private fun buildMessagesArray(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String?,
        options: GenerationOptions,
    ): JsonArray =
        buildJsonArray {
            if (systemPrompt.isNotBlank()) {
                add(systemContentMessage(systemPrompt))
            }
            if (!contextSidecars.isNullOrBlank()) {
                add(systemContentMessage(contextSidecars))
            }
            sessionMessages.forEach { message -> add(message.toWireJson(options)) }
        }

}
