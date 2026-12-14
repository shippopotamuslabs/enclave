package com.browntowndev.enclave.domain.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Parses [append_blocks] tool JSON returned by [com.browntowndev.enclave.application.port.inference.ToolExecutorPort].
 *
 * Providers sometimes deliver the payload as a **JSON string** (double-encoded) at the root. The
 * [AppendBlocksParseOutcome.Parsed] document field may be either a nested JSON object or a
 * **string** containing serialized JSON (defensive parsing for alternate encodings).
 *
 * Outcomes are explicit: a complete payload decodes to [AppendBlocksParseOutcome.Parsed], an
 * ordinary not-complete or error result is [AppendBlocksParseOutcome.NotThisFormat], and a
 * payload that claims completeness but cannot be decoded is
 * [AppendBlocksParseOutcome.Malformed] with a bounded reason (never raw payload content).
 */
object AppendBlocksToolResultParser {
    private val json = Json { ignoreUnknownKeys = true }

    data class CompleteArtifact(
        val title: String,
        /** Canonical JSON string of the Rust `Document` object (version, metadata, blocks). */
        val documentJson: String,
    )

    sealed interface AppendBlocksParseOutcome {
        data class Parsed(
            val artifact: CompleteArtifact,
        ) : AppendBlocksParseOutcome

        data object NotThisFormat : AppendBlocksParseOutcome

        data class Malformed(
            val reason: String,
        ) : AppendBlocksParseOutcome
    }

    @Suppress("ReturnCount")
    fun parseCompleteArtifact(resultJson: String): AppendBlocksParseOutcome {
        if (resultJson.isBlank()) return AppendBlocksParseOutcome.NotThisFormat
        val payload =
            try {
                unwrapToJsonObject(resultJson)
            } catch (_: Exception) {
                return AppendBlocksParseOutcome.Malformed("invalid JSON payload")
            } ?: return AppendBlocksParseOutcome.NotThisFormat
        if ((payload["status"] as? JsonPrimitive)?.content == "error") {
            return AppendBlocksParseOutcome.NotThisFormat
        }
        if (!isCompleteFlag(payload["isComplete"])) return AppendBlocksParseOutcome.NotThisFormat
        val title = (payload["title"] as? JsonPrimitive)?.content ?: "Document"
        val fullDocElement =
            payload["fullDocument"]
                ?: return AppendBlocksParseOutcome.Malformed("complete payload missing fullDocument")
        val fullDocObject =
            elementToJsonObject(fullDocElement)
                ?: return AppendBlocksParseOutcome.Malformed("fullDocument is not a JSON object")
        return AppendBlocksParseOutcome.Parsed(
            CompleteArtifact(title = title, documentJson = fullDocObject.toString()),
        )
    }

    /**
     * Extracts the top-level `artifactId` string field from a tool result
     * payload (ENC-781: result decoding owned here). Returns null for
     * null/blank/malformed payloads or a missing/blank field.
     */
    fun artifactIdFromResultJson(resultJson: String?): String? =
        resultJson
            ?.let { raw ->
                runCatching {
                    json
                        .parseToJsonElement(raw)
                        .let { it as? JsonObject }
                        ?.get("artifactId")
                        ?.let { it as? JsonPrimitive }
                        ?.content
                }.getOrNull()
            }?.takeIf { it.isNotBlank() }

    private fun isCompleteFlag(element: JsonElement?): Boolean =
        when (val e = element) {
            is JsonPrimitive ->
                e.booleanOrNull == true ||
                    e.content.equals("true", ignoreCase = true) ||
                    e.content == "1"
            else -> false
        }

    private fun unwrapToJsonObject(raw: String): JsonObject? {
        var element: JsonElement = json.parseToJsonElement(raw)
        while (element is JsonPrimitive && element.isString) {
            element = json.parseToJsonElement(element.content)
        }
        return element as? JsonObject
    }

    private fun elementToJsonObject(element: JsonElement): JsonObject? =
        when (element) {
            is JsonObject -> element
            is JsonPrimitive -> {
                if (!element.isString) return null
                try {
                    json.parseToJsonElement(element.content) as? JsonObject
                } catch (_: Exception) {
                    null
                }
            }
            else -> null
        }
}
