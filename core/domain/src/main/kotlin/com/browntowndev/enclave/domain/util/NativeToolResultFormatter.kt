package com.browntowndev.enclave.domain.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Utility for formatting and truncating tool results specifically for local (native) models
 * where context windows are limited.
 */
object NativeToolResultFormatter {
    /**
     * Truncates large text fields in tool results to prevent context window overflow.
     * Focused on 'content' (search) and 'raw_content' (extract) fields.
     *
     * Calculates a strict budget based on the context window and used tokens,
     * using accurate token counting via [TokenCounter] when provided.
     */
    fun truncateToolResult(
        resultJson: String,
        contextWindowTokens: Int,
        estimatedUsedTokens: Int,
        bufferTokens: Int = 1000,
        tokenCounter: TokenCounter = JTokkitTokenCounter,
        modelId: String? = null,
    ): String {
        return try {
            val availableTokens = contextWindowTokens - estimatedUsedTokens - bufferTokens
            if (availableTokens <= 0) {
                return """{"error": "cannot read page, context window too full"}"""
            }

            val payload = Json.parseToJsonElement(resultJson).jsonObject
            val results = payload["results"]?.jsonArray ?: return resultJson
            if (results.isEmpty()) return resultJson

            // Divide available tokens across results, then use token counter
            // for precise truncation. If modelId is unavailable, fall back to the
            // standard 4-chars-per-token BPE estimate.
            val maxTokensPerResult = maxOf(10, availableTokens / results.size)
            val maxCharsPerResult = maxOf(100, maxTokensPerResult * 4) // fallback BPE estimate

            var truncated = false
            val newResults =
                buildJsonArray {
                    for (itemElement in results) {
                        val (newItem, wasTruncated) =
                            truncateLongFields(
                                item = itemElement.jsonObject,
                                maxTokensPerResult = maxTokensPerResult,
                                maxCharsPerResult = maxCharsPerResult,
                                tokenCounter = tokenCounter,
                                modelId = modelId,
                            )
                        if (wasTruncated) truncated = true
                        add(newItem)
                    }
                }

            if (truncated) {
                rebuildPayloadWithTruncatedResults(payload, newResults)
            } else {
                resultJson
            }
        } catch (_: Exception) {
            degradedTruncate(resultJson, contextWindowTokens, estimatedUsedTokens, bufferTokens)
        }
    }

    /**
     * Truncates the long text fields ('content' for search, 'raw_content' for
     * extract) of a single result item to the char limit when over budget.
     * Returns the rebuilt item and whether any field was truncated.
     */
    private fun truncateLongFields(
        item: JsonObject,
        maxTokensPerResult: Int,
        maxCharsPerResult: Int,
        tokenCounter: TokenCounter,
        modelId: String?,
    ): Pair<JsonObject, Boolean> {
        var truncated = false
        val newItemMap = item.toMutableMap()
        listOf("content", "raw_content").forEach { field ->
            val original = item[field]?.jsonPrimitive?.content ?: ""
            if (
                shouldTruncateField(
                    original = original,
                    maxTokensPerResult = maxTokensPerResult,
                    maxCharsPerResult = maxCharsPerResult,
                    tokenCounter = tokenCounter,
                    modelId = modelId,
                )
            ) {
                // Truncate to the char-based limit (still needed even with precise
                // counting, since we can't remove tokens precisely from strings).
                newItemMap[field] = JsonPrimitive(original.take(maxCharsPerResult) + "... (truncated for context)")
                truncated = true
            }
        }
        return JsonObject(newItemMap) to truncated
    }

    /**
     * Uses [tokenCounter] for a precise decision when modelId is available,
     * otherwise falls back to the BPE-estimated char limit.
     */
    private fun shouldTruncateField(
        original: String,
        maxTokensPerResult: Int,
        maxCharsPerResult: Int,
        tokenCounter: TokenCounter,
        modelId: String?,
    ): Boolean =
        if (modelId != null) {
            tokenCounter.countTokens(original, modelId) > maxTokensPerResult
        } else {
            original.length > maxCharsPerResult
        }

    /** Rebuilds the top-level payload with [newResults] swapped in for "results". */
    private fun rebuildPayloadWithTruncatedResults(
        payload: JsonObject,
        newResults: JsonArray,
    ): String =
        buildJsonObject {
            payload.forEach { (k, v) ->
                if (k == "results") {
                    put(k, newResults)
                } else {
                    put(k, v)
                }
            }
        }.toString()

    /**
     * Last-resort truncation when structured truncation fails: the over-budget
     * input must never be returned as if truncated, so fall back to a hard
     * substring within the same character budget (or the input itself when it
     * already fits, e.g. short invalid JSON).
     */
    private fun degradedTruncate(
        resultJson: String,
        contextWindowTokens: Int,
        estimatedUsedTokens: Int,
        bufferTokens: Int,
    ): String {
        val availableTokens = contextWindowTokens - estimatedUsedTokens - bufferTokens
        if (availableTokens <= 0) {
            return """{"error": "cannot read page, context window too full"}"""
        }
        val maxChars = maxOf(100, availableTokens * 4)
        return if (resultJson.length <= maxChars) {
            resultJson
        } else {
            resultJson.take(maxChars) + "... (truncated for context)"
        }
    }

    /**
     * Truncates a tool result string to fit within the context window for API models.
     * Unlike [truncateToolResult] which understands Tavily result structure,
     * this method handles any string result by truncating it to fit within the
     * available token budget.
     *
     * Returns the original string if it fits, or a truncated version with a marker.
     * If [availableTokens] is <= 0, returns a minimal error JSON.
     */
    fun truncateForApiContext(
        resultJson: String,
        availableTokens: Int,
        tokenCounter: TokenCounter = JTokkitTokenCounter,
        modelId: String? = null,
    ): String {
        if (availableTokens <= 0) {
            return """{"error": "cannot read page, context window too full"}"""
        }
        val resultTokens = tokenCounter.countTokens(resultJson, modelId)
        if (resultTokens <= availableTokens) {
            return resultJson
        }
        // Truncate to the available token budget using BPE estimate.
        // We can't precisely remove tokens from strings, so we truncate by
        // character count and add a truncation marker.
        val maxChars = maxOf(100, availableTokens * 4)
        return resultJson.take(maxChars) + "... (truncated for context)"
    }

    /**
     * Tool-result payload for a rejected live-voice tool call (ENC-781:
     * wire shaping owned here, consumed by the live-voice coordinator).
     */
    fun toolNotAllowedResultJson(toolName: String): String =
        buildJsonObject {
            put("error", "tool_not_allowed")
            put("tool", toolName)
        }.toString()

    /** Tool-result payload for a failed live-voice tool execution (ENC-781). */
    fun toolErrorResultJson(message: String?): String =
        buildJsonObject {
            put("error", message ?: "tool execution failed")
        }.toString()

    /** Tool-result payload when the user declines a tainted outbound live-voice tool call (ENC-788). */
    fun toolOutboundBlockedResultJson(): String =
        buildJsonObject {
            put("error", "outbound_tool_blocked")
            put("reason", "User declined outbound network request after private vault access.")
        }.toString()

    /**
     * Parses URLs from model output, handling both comma-separated strings and JSON-like arrays.
     */
    fun parseUrls(rawUrls: String): List<String> =
        when {
            rawUrls.contains(",") -> {
                rawUrls
                    .split(",")
                    .map { it.trim(' ', '"', '\'', '[', ']') }
                    .filter { it.startsWith("http") }
            }
            rawUrls.startsWith("[") -> {
                try {
                    val array = Json.parseToJsonElement(rawUrls).jsonArray
                    array.map { it.jsonPrimitive.content }
                } catch (_: Exception) {
                    listOf(rawUrls.trim(' ', '"', '\''))
                }
            }
            else -> listOf(rawUrls.trim(' ', '"', '\''))
        }
}
