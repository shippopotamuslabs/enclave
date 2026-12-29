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

internal fun systemContentMessage(content: String): JsonObject =
    buildJsonObject {
        put("role", "system")
        put("content", content)
    }

internal fun buildToolsArray(availableTools: List<ToolDefinition>): JsonArray =
    buildJsonArray {
        availableTools
            .sortedBy { it.name }
            .forEach { tool ->
                add(buildToolObject(tool))
            }
    }

internal fun buildToolObject(tool: ToolDefinition): JsonObject =
    buildJsonObject {
        put("type", "function")
        putJsonObject("function") {
            put("name", tool.name)
            if (tool.description.isNotBlank()) put("description", tool.description)
            runCatching { put("parameters", Json.parseToJsonElement(tool.parametersJson)) }
        }
    }

internal fun JsonObjectBuilder.putSamplingOptions(options: GenerationOptions) {
    if (!options.temperatureDisabled) options.temperature?.let { put("temperature", it.toDouble()) }
    if (!options.topPDisabled) options.topP?.let { put("top_p", it.toDouble()) }
    if (!options.maxTokensDisabled) options.maxTokens?.let { put("max_tokens", it) }
}

internal fun AgentLoopMessage.toWireJson(options: GenerationOptions): JsonObject {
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

internal fun toolResultWire(
    toolCallId: String,
    content: String,
): JsonObject =
    buildJsonObject {
        put("role", "tool")
        put("tool_call_id", toolCallId)
        put("content", content.ifBlank { "{}" })
    }

internal fun engineInternalWire(content: String): JsonObject =
    buildJsonObject {
        put("role", "system")
        put("content", EngineInternalMessageMapper.formatForProviderWire(content))
    }

internal fun roleContentWire(
    roleValue: String,
    content: String,
): JsonObject =
    buildJsonObject {
        put("role", roleValue)
        put("content", content)
    }

internal fun assistantWire(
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

internal fun buildKeptToolCallsArray(keptCalls: List<RawToolCallRef>): JsonArray =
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
