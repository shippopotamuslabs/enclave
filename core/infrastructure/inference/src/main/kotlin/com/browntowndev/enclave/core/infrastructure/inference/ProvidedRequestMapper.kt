package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.infrastructure.inference.wire.RawToolCallRef
import com.browntowndev.enclave.core.infrastructure.inference.wire.metadata
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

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

    private fun systemContentMessage(content: String): JsonObject =
        buildJsonObject {
            put("role", "system")
            put("content", content)
        }

    private fun buildToolsArray(availableTools: List<ToolDefinition>): JsonArray =
        buildJsonArray {
            availableTools.forEach { tool ->
                add(buildToolObject(tool))
            }
        }

    private fun buildToolObject(tool: ToolDefinition): JsonObject =
        buildJsonObject {
            put("type", "function")
            putJsonObject("function") {
                put("name", tool.name)
                if (tool.description.isNotBlank()) put("description", tool.description)
                runCatching { put("parameters", Json.parseToJsonElement(tool.parametersJson)) }
            }
        }

    private fun JsonObjectBuilder.putSamplingOptions(options: GenerationOptions) {
        if (!options.temperatureDisabled) options.temperature?.let { put("temperature", it.toDouble()) }
        if (!options.topPDisabled) options.topP?.let { put("top_p", it.toDouble()) }
        if (!options.maxTokensDisabled) options.maxTokens?.let { put("max_tokens", it) }
    }

    private fun AgentLoopMessage.toWireJson(options: GenerationOptions): JsonObject {
        val meta = metadata()
        val toolCallId = meta.toolCallId
        return when {
            toolCallId != null -> toolResultWire(toolCallId = toolCallId, content = content)
            meta.isEngineInternal -> engineInternalWire(content)
            role == Role.ASSISTANT -> assistantWire(meta = meta, content = content, options = options)
            role == Role.SYSTEM -> roleContentWire(roleValue = "system", content = content)
            else -> roleContentWire(roleValue = "user", content = content)
        }
    }

    private fun toolResultWire(
        toolCallId: String,
        content: String,
    ): JsonObject =
        buildJsonObject {
            put("role", "tool")
            put("tool_call_id", toolCallId)
            put("content", content.ifBlank { "{}" })
        }

    private fun engineInternalWire(content: String): JsonObject =
        buildJsonObject {
            put("role", "system")
            put("content", EngineInternalMessageMapper.formatForProviderWire(content))
        }

    private fun roleContentWire(
        roleValue: String,
        content: String,
    ): JsonObject =
        buildJsonObject {
            put("role", roleValue)
            put("content", content)
        }

    private fun assistantWire(
        meta: com.browntowndev.enclave.core.infrastructure.inference.wire.AgentLoopMessageMetadata,
        content: String,
        options: GenerationOptions,
    ): JsonObject =
        buildJsonObject {
            put("role", "assistant")
            var hasBody = content.isNotBlank()
            if (hasBody) put("content", content)
            val keptCalls = meta.rawToolCalls.filter { !it.id.isNullOrBlank() }
            hasBody = hasBody || keptCalls.isNotEmpty()
            if (keptCalls.isNotEmpty()) {
                put("tool_calls", buildKeptToolCallsArray(keptCalls))
            }
            if (options.includeReasoningContentOnRequest) {
                meta.providerReasoningContent?.let { put("reasoning_content", it) }
            }
            if (!hasBody) put("content", "")
        }

    private fun buildKeptToolCallsArray(keptCalls: List<RawToolCallRef>): JsonArray =
        buildJsonArray {
            keptCalls.forEach { call ->
                add(
                    buildJsonObject {
                        put("id", call.id)
                        put("type", "function")
                        putJsonObject("function") {
                            put("name", call.name)
                            put("arguments", call.argumentsJson)
                        }
                    },
                )
            }
        }
}
