package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.AgentModelTurnUsage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.math.BigDecimal

/**
 * Client boundary DTOs for the unified `inferenceGateway` function
 * (ENC-1504), mirroring `functions/src/inference/gatewayBoundary.ts`
 * field for field. Wire DTOs live in infrastructure only; domain models
 * stay wire-free. Null fields are omitted from the JSON body, matching
 * the server parser's absent-means-unset contract.
 */
internal sealed interface EnclaveContentPartDto {
    fun toJson(): JsonObject
}

internal data class EnclaveTextPartDto(
    val text: String,
) : EnclaveContentPartDto {
    override fun toJson(): JsonObject =
        buildJsonObject {
            put("type", "text")
            put("text", text)
        }
}

/** Image part carrying exactly one of [url] or [data] (server-enforced). */
internal data class EnclaveImagePartDto(
    val url: String? = null,
    val data: String? = null,
    val mimeType: String? = null,
) : EnclaveContentPartDto {
    override fun toJson(): JsonObject =
        buildJsonObject {
            put("type", "image")
            url?.let { put("url", it) }
            data?.let { put("data", it) }
            mimeType?.let { put("mimeType", it) }
        }
}

internal data class EnclaveToolCallDto(
    val id: String,
    val name: String,
    val arguments: String,
    val thoughtSignature: String? = null,
) {
    fun toJson(): JsonObject =
        buildJsonObject {
            put("id", id)
            put("name", name)
            put("arguments", arguments)
            thoughtSignature?.takeIf { it.isNotBlank() }?.let { put("thoughtSignature", it) }
        }
}

internal data class EnclaveMessageDto(
    val role: String,
    val content: String? = null,
    val parts: List<EnclaveContentPartDto>? = null,
    val toolCalls: List<EnclaveToolCallDto>? = null,
    val toolCallId: String? = null,
    val reasoningContent: String? = null,
) {
    fun toJson(): JsonObject =
        buildJsonObject {
            put("role", role)
            content?.let { put("content", it) }
            parts?.let { partList ->
                put("parts", buildJsonArray { partList.forEach { add(it.toJson()) } })
            }
            toolCalls?.let { calls ->
                put("toolCalls", buildJsonArray { calls.forEach { add(it.toJson()) } })
            }
            toolCallId?.let { put("toolCallId", it) }
            reasoningContent?.let { put("reasoningContent", it) }
        }
}

internal data class EnclaveToolDefinitionDto(
    val name: String,
    val description: String? = null,
    val parameters: JsonObject,
) {
    fun toJson(): JsonObject =
        buildJsonObject {
            put("name", name)
            description?.let { put("description", it) }
            put("parameters", parameters)
        }
}

internal sealed interface EnclaveToolChoiceDto {
    fun toJson(): JsonElement

    data object Auto : EnclaveToolChoiceDto {
        override fun toJson(): JsonElement = JsonPrimitive("auto")
    }

    data object None : EnclaveToolChoiceDto {
        override fun toJson(): JsonElement = JsonPrimitive("none")
    }

    data object Required : EnclaveToolChoiceDto {
        override fun toJson(): JsonElement = JsonPrimitive("required")
    }

    data class FunctionChoice(
        val name: String,
    ) : EnclaveToolChoiceDto {
        override fun toJson(): JsonElement =
            buildJsonObject {
                put("type", "function")
                put("name", name)
            }
    }
}

internal data class EnclaveRoutingPreferencesDto(
    val order: List<String>? = null,
    val only: List<String>? = null,
    val allowFallbacks: Boolean? = null,
    val requireParameters: Boolean? = null,
    val zdr: Boolean? = null,
    val dataCollection: String? = null,
    val sort: String? = null,
) {
    fun toJson(): JsonObject =
        buildJsonObject {
            order?.let { values -> put("order", JsonArray(values.map { JsonPrimitive(it) })) }
            only?.let { values -> put("only", JsonArray(values.map { JsonPrimitive(it) })) }
            allowFallbacks?.let { put("allowFallbacks", it) }
            requireParameters?.let { put("requireParameters", it) }
            zdr?.let { put("zdr", it) }
            dataCollection?.let { put("dataCollection", it) }
            sort?.let { put("sort", it) }
        }
}

internal data class EnclaveTurnRequestDto(
    val model: String,
    val credentialId: String? = null,
    val systemPrompt: String? = null,
    val volatileContext: String? = null,
    val messages: List<EnclaveMessageDto>,
    val tools: List<EnclaveToolDefinitionDto>? = null,
    val toolChoice: EnclaveToolChoiceDto? = null,
    val temperature: Double? = null,
    val topP: Double? = null,
    val topK: Int? = null,
    val maxTokens: Int? = null,
    val reasoningEffort: String? = null,
    val reasoningBudget: Int? = null,
    val includeReasoningContent: Boolean? = null,
    val openRouterRouting: EnclaveRoutingPreferencesDto? = null,
    val threadId: String? = null,
    val stream: Boolean,
) {
    fun toJson(): JsonObject =
        buildJsonObject {
            put("model", model)
            credentialId?.let { put("credentialId", it) }
            systemPrompt?.let { put("systemPrompt", it) }
            volatileContext?.let { put("volatileContext", it) }
            put("messages", buildJsonArray { messages.forEach { add(it.toJson()) } })
            tools?.let { toolList ->
                put("tools", buildJsonArray { toolList.forEach { add(it.toJson()) } })
            }
            toolChoice?.let { put("toolChoice", it.toJson()) }
            putSamplingFields()
            openRouterRouting?.let { put("openRouterRouting", it.toJson()) }
            threadId?.let { put("threadId", it) }
            put("stream", stream)
        }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putSamplingFields() {
        temperature?.let { put("temperature", it) }
        topP?.let { put("topP", it) }
        topK?.let { put("topK", it) }
        maxTokens?.let { put("maxTokens", it) }
        reasoningEffort?.let { put("reasoningEffort", it) }
        reasoningBudget?.let { put("reasoningBudget", it) }
        includeReasoningContent?.let { put("includeReasoningContent", it) }
    }
}

internal fun JsonObject.gatewayString(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.gatewayInt(key: String): Int? = (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

internal fun parseGatewayUsage(usageObj: JsonObject): AgentModelTurnUsage? {
    val inputTokens = usageObj.gatewayNonNegativeInt("inputTokens")
    val outputTokens = usageObj.gatewayNonNegativeInt("outputTokens")
    val cachedTokens = usageObj.gatewayNonNegativeInt("cachedTokens")
    val reasoningTokens = usageObj.gatewayNonNegativeInt("reasoningTokens")
    val costUsd =
        (usageObj["costUsd"] as? JsonPrimitive)
            ?.contentOrNull
            ?.let { runCatching { BigDecimal(it) }.getOrNull() }
            ?.takeIf { it >= BigDecimal.ZERO }
    val hasAny =
        inputTokens != null ||
            outputTokens != null ||
            cachedTokens != null ||
            reasoningTokens != null ||
            costUsd != null
    return if (hasAny) {
        AgentModelTurnUsage(
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            cacheReadInputTokens = cachedTokens,
            reportedCostUsd = costUsd,
            reasoningTokens = reasoningTokens,
        )
    } else {
        null
    }
}

internal fun JsonObject.gatewayNonNegativeInt(key: String): Int? {
    val raw = (this[key] as? JsonPrimitive)?.contentOrNull ?: return null
    return (raw.toIntOrNull() ?: raw.toDoubleOrNull()?.toInt())?.takeIf { it >= 0 }
}
