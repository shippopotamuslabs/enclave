package com.browntowndev.enclave.domain.util

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

object ArtifactBlockUtil {
    /**
     * Visible text for one block. Malformed elements degrade per element: a bad list item,
     * table cell, or table row is skipped without blanking the remaining elements.
     */
    fun getVisibleText(block: JsonElement): String {
        val obj = block as? JsonObject ?: return ""
        val type = (obj["type"] as? JsonPrimitive)?.content ?: return ""
        return when (type) {
            "heading", "paragraph", "code" -> (obj["text"] as? JsonPrimitive)?.content ?: ""
            "list" ->
                ((obj["items"] as? JsonArray)?.mapNotNull { primitiveContent(it) } ?: emptyList())
                    .joinToString("\n")
            "table" -> tableText(obj)
            "math" -> (obj["latex"] as? JsonPrimitive)?.content ?: ""
            else -> ""
        }
    }

    private fun tableText(obj: JsonObject): String {
        val header = cellRowText(obj["header"])
        val rows =
            (obj["rows"] as? JsonArray)?.mapNotNull { row ->
                (row as? JsonArray)?.let { cellRowText(it) }
            } ?: emptyList()
        return "$header\n${rows.joinToString("\n")}"
    }

    private fun cellRowText(element: JsonElement?): String =
        ((element as? JsonArray)?.mapNotNull { primitiveContent(it) } ?: emptyList()).joinToString(" | ")

    private fun primitiveContent(element: JsonElement): String? = (element as? JsonPrimitive)?.content
}
