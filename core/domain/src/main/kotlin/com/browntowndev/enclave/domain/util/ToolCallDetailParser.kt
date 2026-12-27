package com.browntowndev.enclave.domain.util

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One labeled expanded field parsed from a tool-call detail payload (ENC-1197). */
data class ToolCallDetailField(
    val key: String,
    val value: String,
)

/**
 * One result-list row parsed from a tool-call detail payload (ENC-1197).
 * [titleLabel] / [valueLabel] carry the tabular source keys (ENC-1197
 * mockup pass) so the sheet can head a two-column output table; detail
 * rows leave them null.
 */
data class ToolCallDetailRow(
    val title: String,
    val subtitle: String? = null,
    val titleLabel: String? = null,
    val valueLabel: String? = null,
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
 * content field on the result, tabular result payloads (arrays of objects)
 * become bounded result rows, and everything else falls back to primitive
 * argument fields. Presentation maps this to Ui models; raw JSON never
 * reaches the structured rendering. Field values are bounded so a large
 * string argument renders truncated outside the Raw toggle, not in full.
 */
object ToolCallDetailParser {
    private const val MAX_RESULT_ROWS = 8
    private const val EXTRACT_PREVIEW_CHARS = 600
    private const val MAX_FIELD_VALUE_CHARS = 600

    fun parse(
        toolName: String,
        argumentsJson: String,
        resultJson: String?,
        detailJson: String?,
    ): ToolCallDetail {
        val detail = detailJson?.let { ToolJsonHelpers.parseObjectOrNull(it) }
        val fields =
            detail?.let { fieldsFrom(it, skipKeys = RESULT_ROW_KEYS) }
                ?.takeIf { it.isNotEmpty() }
                ?: fieldsFrom(ToolJsonHelpers.parseObjectOrNull(argumentsJson), skipKeys = emptySet())
        val detailRows = detailRows(detail)
        return ToolCallDetail(
            fields = fields,
            rows = detailRows.ifEmpty { tabularRows(resultJson) },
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
            ToolCallDetailRow(title = title.bounded(), subtitle = url?.let { ToolJsonHelpers.hostOf(it) })
        }
    }

    /**
     * Tabular result payloads: a top-level array of objects, or the first
     * array-of-objects field of a result object. Each row shows the first
     * primitive fields (bounded); the rest stays behind the Raw toggle.
     */
    private fun tabularRows(resultJson: String?): List<ToolCallDetailRow> {
        if (resultJson.isNullOrBlank()) return emptyList()
        val root =
            try {
                ToolJsonHelpers.json.parseToJsonElement(resultJson)
            } catch (_: Exception) {
                return emptyList()
            }
        val array =
            when (root) {
                is JsonArray -> root
                is JsonObject -> root.values.firstOrNull { value ->
                    value is JsonArray && value.firstOrNull() is JsonObject
                } as? JsonArray ?: return emptyList()
                else -> return emptyList()
            }
        return array.take(MAX_RESULT_ROWS).mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val primitives =
                row.entries.mapNotNull { (key, value) ->
                    fieldValueText(value)?.let { key to it }
                }
            if (primitives.isEmpty()) {
                null
            } else {
                val title = primitives.first().let { (_, value) -> value.bounded() }
                val subtitle =
                    primitives.getOrNull(1)?.let { (key, value) ->
                        if (key == "url") ToolJsonHelpers.hostOf(value) else value.bounded()
                    }
                ToolCallDetailRow(
                    title = title,
                    subtitle = subtitle,
                    titleLabel = primitives.firstOrNull()?.first,
                    valueLabel = primitives.getOrNull(1)?.first,
                )
            }
        }
    }

    private fun extractPreviewText(
        toolName: String,
        resultJson: String?,
    ): String? {
        if (toolName != ToolDefinition.WEB_EXTRACT.name) return null
        val resultObject = resultJson?.let { ToolJsonHelpers.parseObjectOrNull(it) }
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
                    ToolCallDetailField(key = key, value = value.bounded())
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

    private fun String.bounded(): String =
        if (length <= MAX_FIELD_VALUE_CHARS) this else take(MAX_FIELD_VALUE_CHARS) + "…"

    private val RESULT_ROW_KEYS: Set<String> = setOf("results")
}
