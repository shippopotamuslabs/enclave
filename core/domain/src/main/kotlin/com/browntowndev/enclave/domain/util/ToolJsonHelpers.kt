package com.browntowndev.enclave.domain.util

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Shared JSON/text helpers for the tool detail shapes (ENC-1197 chomp fix):
 * one Json instance, one object parser, one host extractor, and one
 * display-name strip shared by [ToolResultSummarizer] and
 * [ToolCallDetailParser] so the two owners cannot drift apart.
 */
internal object ToolJsonHelpers {
    val json = Json { ignoreUnknownKeys = true }

    fun parseObjectOrNull(text: String): JsonObject? =
        try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        }

    fun hostOf(url: String): String =
        url.removePrefix("https://").removePrefix("http://").removePrefix("www.")
            .split('/', '?', '#').firstOrNull()?.ifBlank { null } ?: url

    /** Display name with the trailing ellipsis stripped; falls back to the tool name. */
    fun strippedDisplayName(definition: ToolDefinition): String? =
        definition.displayName?.removeSuffix("...")?.trim()?.ifBlank { null }

    fun displayName(toolName: String): String =
        ToolDefinition.fromName(toolName)?.let { strippedDisplayName(it) } ?: toolName
}
