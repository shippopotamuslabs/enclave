package com.browntowndev.enclave.domain.util

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One labeled expanded field parsed from a tool-call detail payload (ENC-1197). */
data class ToolCallDetailField(
    val key: String,
    val value: String,
)

/** One result-list row parsed from a tool-call detail payload (ENC-1197). */
data class ToolCallDetailRow(
    val title: String,
    val subtitle: String? = null,
)

/** Structured expanded detail for one tool call (ENC-1197): fields, result rows, extract preview. */
data class ToolCallDetail(
    val fields: List<ToolCallDetailField> = emptyList(),
    val rows: List<ToolCallDetailRow> = emptyList(),
    val previewText: String? = null,
)

/**
 * Parses a captured tool call's structured detail (ENC-1197) beside
 * [ToolResultSummarizer], which owns the detailJson shapes: search payloads
 * carry a results list, extract payloads carry url/host/size fields plus a
 * content field on the result, and everything else falls back to primitive
 * argument fields. Presentation maps this to Ui models; raw JSON never
 * reaches the structured rendering.
 */
object ToolCallDetailParser {
    private val json = Json { ignoreUnknownKeys = true }
    private const val MAX_RESULT_ROWS = 8
    private const val EXTRACT_PREVIEW_CHARS = 600

    fun parse(
        toolName: String,
        argumentsJson: String,
        resultJson: String?,
        detailJson: String?,
    ): ToolCallDetail {
        val detail = detailJson?.let { parseObjectOrNull(it) }
        val fields =
            detail?.let { fieldsFrom(it, skipKeys = RESULT_ROW_KEYS) }
                ?.takeIf { it.isNotEmpty() }
                ?: fieldsFrom(parseObjectOrNull(argumentsJson), skipKeys = emptySet())
        return ToolCallDetail(
            fields = fields,
            rows = detailRows(detail),
            previewText = extractPreviewText(toolName, resultJson),
        )
    }

    private fun detailRows(detail: JsonObject?): List<ToolCallDetailRow> {
        val results = detail?.get("results") as? JsonArray ?: return emptyList()
        return results.take(MAX_RESULT_ROWS).mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val title =
                (row["title"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
            val url = (row["url"] as? JsonPrimitive)?.content
            ToolCallDetailRow(title = title, subtitle = url?.let { domainOf(it) })
        }
    }

    private fun extractPreviewText(
        toolName: String,
        resultJson: String?,
    ): String? {
        if (toolName != ToolDefinition.WEB_EXTRACT.name) return null
        val resultObject = resultJson?.let { parseObjectOrNull(it) }
        val content =
            listOf("content", "text")
                .firstNotNullOfOrNull { key ->
                    (resultObject?.get(key) as? JsonPrimitive)
                        ?.takeIf { it.isString }
                        ?.content
                        ?.takeIf { it.isNotBlank() }
                } ?: return null
        return content.take(EXTRACT_PREVIEW_CHARS)
    }

    private fun fieldsFrom(
        obj: JsonObject?,
        skipKeys: Set<String>,
    ): List<ToolCallDetailField> =
        obj?.entries?.mapNotNull { (key, element) ->
            if (key in skipKeys) {
                null
            } else {
                fieldValueText(element)?.let { value ->
                    ToolCallDetailField(key = key, value = value)
                }
            }
        } ?: emptyList()

    private fun fieldValueText(element: JsonElement): String? =
        when (element) {
            is JsonPrimitive ->
                if (element.isString) {
                    element.content.takeIf { it.isNotBlank() }
                } else {
                    element.content
                }
            is JsonArray ->
                element.mapNotNull { item ->
                    (item as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                }.joinToString(", ").takeIf { it.isNotBlank() }
            is JsonObject -> null
        }

    private fun domainOf(url: String): String =
        url.removePrefix("https://").removePrefix("http://").removePrefix("www.")
            .split('/', '?', '#').firstOrNull()?.ifBlank { null } ?: url

    private fun parseObjectOrNull(text: String): JsonObject? =
        try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        }

    private val RESULT_ROW_KEYS: Set<String> = setOf("results")
}
