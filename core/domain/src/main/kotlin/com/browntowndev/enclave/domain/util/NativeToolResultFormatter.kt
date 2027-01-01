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
    private const val TRUNCATION_SUFFIX = "... (truncated for context)"
    private const val CONTEXT_FULL_ERROR_JSON = """{"error": "cannot read page, context window too full"}"""
    private const val CHARS_PER_TOKEN = 4
    private const val MIN_MAX_CHARS = 100

    private data class TruncationBudget(
        val maxTokensPerResult: Int,
        val tokenCounter: TokenCounter,
        val modelId: String?,
    ) {
        /** Char limit from the fallback BPE estimate (4 chars/token, min 100). */
        val maxCharsPerResult: Int = maxOf(MIN_MAX_CHARS, maxTokensPerResult * CHARS_PER_TOKEN)

        /**
         * Uses [tokenCounter] for a precise decision when modelId is available,
         * otherwise falls back to the BPE-estimated char limit.
         */
        fun shouldTruncate(original: String): Boolean =
            if (modelId != null) {
                tokenCounter.countTokens(original, modelId) > maxTokensPerResult
            } else {
                original.length > maxCharsPerResult
            }
    }

    /**
     * Truncates large text fields in tool results to prevent context window overflow.
     * Focused on 'content' (search) and 'raw_content' (extract) fields.
     *
     * Calculates a strict budget based on the context window and used tokens,
     * using accurate token counting via [TokenCounter] when provided.
     */

    /** Inputs for [truncateToolResult]: payload, context window and used-token counts, buffer, and token counter. */
    data class TruncateInput(
        val resultJson: String,
        val contextWindowTokens: Int,
        val estimatedUsedTokens: Int,
        val bufferTokens: Int = 1000,
        val tokenCounter: TokenCounter = JTokkitTokenCounter,
        val modelId: String? = null,
    )

    fun truncateToolResult(input: TruncateInput): String {
        return try {
            val availableTokens = input.contextWindowTokens - input.estimatedUsedTokens - input.bufferTokens
            if (availableTokens <= 0) {
                return CONTEXT_FULL_ERROR_JSON
            }

            val payload = Json.parseToJsonElement(input.resultJson).jsonObject
            val results = payload["results"]?.jsonArray ?: return input.resultJson
            if (results.isEmpty()) return input.resultJson

            // Divide available tokens across results, then use token counter
            // for precise truncation. If modelId is unavailable, fall back to the
            // standard 4-chars-per-token BPE estimate.
            val maxTokensPerResult = maxOf(10, availableTokens / results.size)
            val budget =
                TruncationBudget(
                    maxTokensPerResult = maxTokensPerResult,
                    tokenCounter = input.tokenCounter,
                    modelId = input.modelId,
                )

            var truncated = false
            val newResults =
                buildJsonArray {
                    for (itemElement in results) {
                        val (newItem, wasTruncated) =
                            truncateLongFields(
                                item = itemElement.jsonObject,
                                budget = budget,
                            )
                        if (wasTruncated) truncated = true
                        add(newItem)
                    }
                }

            if (truncated) {
                rebuildPayloadWithTruncatedResults(payload, newResults)
            } else {
                input.resultJson
            }
        } catch (_: Exception) {
            degradedTruncate(input.resultJson, input.contextWindowTokens, input.estimatedUsedTokens, input.bufferTokens)
        }
    }

    /**
     * Truncates the long text fields ('content' for search, 'raw_content' for
     * extract) of a single result item to the char limit when over budget.
     * Returns the rebuilt item and whether any field was truncated.
     */
    private fun truncateLongFields(
        item: JsonObject,
        budget: TruncationBudget,
    ): Pair<JsonObject, Boolean> {
        var truncated = false
        val newItemMap = item.toMutableMap()
        listOf("content", "raw_content").forEach { field ->
            val original = item[field]?.jsonPrimitive?.content ?: ""
            if (budget.shouldTruncate(original)) {
                // Truncate to the char-based limit (still needed even with precise
                // counting, since we can't remove tokens precisely from strings).
                newItemMap[field] = JsonPrimitive(original.take(budget.maxCharsPerResult) + TRUNCATION_SUFFIX)
                truncated = true
            }
        }
        return JsonObject(newItemMap) to truncated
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
            return CONTEXT_FULL_ERROR_JSON
        }
        val maxChars = maxOf(MIN_MAX_CHARS, availableTokens * CHARS_PER_TOKEN)
        return if (resultJson.length <= maxChars) {
            resultJson
        } else {
            resultJson.take(maxChars) + TRUNCATION_SUFFIX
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
            return CONTEXT_FULL_ERROR_JSON
        }
        val resultTokens = tokenCounter.countTokens(resultJson, modelId)
        if (resultTokens <= availableTokens) {
            return resultJson
        }
        // Truncate to the available token budget using BPE estimate.
        // We can't precisely remove tokens from strings, so we truncate by
        // character count and add a truncation marker.
        val maxChars = maxOf(MIN_MAX_CHARS, availableTokens * CHARS_PER_TOKEN)
        return resultJson.take(maxChars) + TRUNCATION_SUFFIX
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
