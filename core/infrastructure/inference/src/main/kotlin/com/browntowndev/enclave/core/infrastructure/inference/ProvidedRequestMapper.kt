package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.infrastructure.inference.wire.metadata
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Chat-Completions request-body building for Provided inference (ENC-1148),
 * extracted from [ProvidedInferenceServiceImpl] following the per-provider
 * request-mapper pattern (e.g. `OpenAiRequestMapper`): the wire shape lives
 * here, the service only orchestrates transport.
 */
internal object ProvidedRequestMapper {
    fun buildRequestBody(
        catalogModelId: String,
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String?,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        options: GenerationOptions,
    ): JsonObject =
        buildJsonObject {
            put("model", catalogModelId)
            put("stream", true)
            put(
                "messages",
                buildJsonArray {
                    if (systemPrompt.isNotBlank()) {
                        add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                    }
                    if (!contextSidecars.isNullOrBlank()) {
                        add(buildJsonObject { put("role", "system"); put("content", contextSidecars) })
                    }
                    sessionMessages.forEach { message -> add(message.toWireJson(options)) }
                },
            )
            if (allowToolCall && availableTools.isNotEmpty()) {
                put(
                    "tools",
                    buildJsonArray {
                        availableTools.forEach { tool ->
                            add(
                                buildJsonObject {
                                    put("type", "function")
                                    putJsonObject("function") {
                                        put("name", tool.name)
                                        if (tool.description.isNotBlank()) put("description", tool.description)
                                        runCatching { put("parameters", Json.parseToJsonElement(tool.parametersJson)) }
                                    }
                                },
                            )
                        }
                    },
                )
                put("tool_choice", "auto")
            }
            if (!options.temperatureDisabled) options.temperature?.let { put("temperature", it.toDouble()) }
            if (!options.topPDisabled) options.topP?.let { put("top_p", it.toDouble()) }
            if (!options.maxTokensDisabled) options.maxTokens?.let { put("max_tokens", it) }
        }

    private fun AgentLoopMessage.toWireJson(options: GenerationOptions): JsonObject {
        val meta = metadata()
        return buildJsonObject {
            when {
                meta.toolCallId != null -> {
                    put("role", "tool")
                    put("tool_call_id", meta.toolCallId)
                    put("content", content.ifBlank { "{}" })
                }
                meta.isEngineInternal -> {
                    val wireText = EngineInternalMessageMapper.formatForProviderWire(content)
                    put("role", "system")
                    put("content", wireText)
                }
                role == Role.ASSISTANT -> {
                    put("role", "assistant")
                    var hasBody = content.isNotBlank()
                    if (hasBody) put("content", content)
                    val keptCalls = meta.rawToolCalls.filter { !it.id.isNullOrBlank() }
                    hasBody = hasBody || keptCalls.isNotEmpty()
                    if (keptCalls.isNotEmpty()) {
                        put(
                            "tool_calls",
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
                            },
                        )
                    }
                    if (options.includeReasoningContentOnRequest) {
                        meta.providerReasoningContent?.let { put("reasoning_content", it) }
                    }
                    if (!hasBody) put("content", "")
                }
                role == Role.SYSTEM -> {
                    put("role", "system")
                    put("content", content)
                }
                else -> {
                    put("role", "user")
                    put("content", content)
                }
            }
        }
    }
}
