package com.browntowndev.enclave.domain.util

import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** One-line human summary of a finished tool call, plus optional structured detail JSON. */
data class ToolResultSummary(
    val summary: String,
    val detailJson: String? = null,
    val failureMessage: String? = null,
)

/**
 * Builds the display summary stored on a captured tool-call record (ENC-1195).
 * Sits beside the result parsers ([WebSearchResultParser], [MediaResultParser],
 * [AppendBlocksToolResultParser]) and reuses them where a family has one.
 * Every family falls back to [generic] on unrecognized payloads, and
 * [summarizeSafely] degrades any throwing summarizer to [generic] so a
 * summary failure can never fail the tool call itself.
 */
object ToolResultSummarizer {
    private val json = Json { ignoreUnknownKeys = true }

    private val webSearchTools = setOf(ToolDefinition.WEB_SEARCH.name, ToolDefinition.X_SEARCH.name)
    private val artifactTools =
        setOf(
            ToolDefinition.START_ARTIFACT.name,
            ToolDefinition.APPEND_BLOCKS.name,
            ToolDefinition.GENERATE_ARTIFACT.name,
            ToolDefinition.SEARCH_CURRENT_ARTIFACT.name,
        )
    private val mediaTools =
        setOf(
            ToolDefinition.GENERATE_IMAGE.name,
            ToolDefinition.GENERATE_VIDEO.name,
            ToolDefinition.GENERATE_MUSIC.name,
        )
    private val primaryArgKeys =
        listOf("query", "title", "prompt", "url", "urls", "reference_id", "name", "text", "input")

    fun summarize(
        toolName: String,
        argumentsJson: String,
        resultJson: String,
        softFailure: Boolean = false,
    ): ToolResultSummary {
        val resultObj = parseObject(resultJson)
        fun stringField(vararg names: String): String? =
            names.firstNotNullOfOrNull { name ->
                (resultObj?.get(name) as? JsonPrimitive)
                    ?.takeIf { it.isString }
                    ?.content
                    ?.takeIf { it.isNotBlank() }
            }
        val errorField = stringField("error")
        if (softFailure || errorField != null) {
            val message =
                errorField ?: stringField("message", "reason") ?: "Tool execution failed"
            return ToolResultSummary(
                summary = "${displayName(toolName)}: failed - $message",
                failureMessage = message,
            )
        }
        return when (toolName) {
            in webSearchTools -> summarizeWebSearch(argumentsJson, resultJson) ?: generic(toolName, argumentsJson)
            ToolDefinition.WEB_EXTRACT.name ->
                summarizeWebExtract(argumentsJson, resultJson) ?: generic(toolName, argumentsJson)
            in artifactTools -> summarizeArtifact(toolName, argumentsJson, resultJson)
            in mediaTools -> summarizeMedia(toolName, argumentsJson, resultJson)
            else -> generic(toolName, argumentsJson)
        }
    }

    /**
     * Runs [summarize]; any throwable degrades to the [generic] form so
     * summarization never fails the call. This is the one safety seam:
     * callers that inject a custom summarizer wrap it themselves.
     */
    fun summarizeSafely(
        toolName: String,
        argumentsJson: String,
        resultJson: String,
        softFailure: Boolean = false,
    ): ToolResultSummary =
        try {
            summarize(toolName, argumentsJson, resultJson, softFailure)
        } catch (_: Throwable) {
            generic(toolName, argumentsJson)
        }

    /** Generic fallback: display name plus the primary argument value, when present. */
    fun generic(
        toolName: String,
        argumentsJson: String,
    ): ToolResultSummary {
        val display = displayName(toolName)
        fun argumentText(element: JsonElement?): String? =
            when (element) {
                is JsonPrimitive ->
                    if (element.isString) element.content.takeIf { it.isNotBlank() } else null
                is JsonArray ->
                    (element.firstOrNull() as? JsonPrimitive)
                        ?.takeIf { it.isString }
                        ?.content
                        ?.takeIf { it.isNotBlank() }
                else -> null
            }
        val obj = parseObject(argumentsJson)
        val primary =
            obj?.let { o ->
                primaryArgKeys.firstNotNullOfOrNull { key -> argumentText(o[key]) }
                    ?: o.values.firstNotNullOfOrNull { element -> argumentText(element) }
            }
        return ToolResultSummary(summary = if (primary.isNullOrBlank()) display else "$display: $primary")
    }

    private fun summarizeWebSearch(
        argumentsJson: String,
        resultJson: String,
    ): ToolResultSummary? {
        val sources =
            WebSearchResultParser
                .parse(MessageId("tool-result"), resultJson)
                .parsedOrNull()
                ?: return null
        val query = firstFieldContent(parseObject(argumentsJson), stringOnly = true, "query")
        val queryPart = query?.let { " for \"$it\"" } ?: ""
        val summary = "Searched the web$queryPart - ${sources.size} result${if (sources.size == 1) "" else "s"}"
        val detail =
            buildJsonObject {
                query?.let { put("query", it) }
                put("count", sources.size)
                putJsonArray("results") {
                    sources.forEach { source ->
                        add(
                            buildJsonObject {
                                put("title", source.title)
                                put("url", source.url)
                            },
                        )
                    }
                }
            }.toString()
        return ToolResultSummary(summary = summary, detailJson = detail)
    }

    private fun summarizeWebExtract(
        argumentsJson: String,
        resultJson: String,
    ): ToolResultSummary? {
        val resultObj = parseObject(resultJson)
        val argsObj = parseObject(argumentsJson)
        val url =
            firstFieldContent(resultObj, stringOnly = true, "url") ?: firstFieldContent(argsObj, stringOnly = true, "url")
                ?: (argsObj?.get("urls") as? JsonArray)
                    ?.firstOrNull()
                    ?.let { element ->
                        (element as? JsonPrimitive)
                            ?.takeIf { it.isString }
                            ?.content
                            ?.takeIf { it.isNotBlank() }
                    }
                ?: return null
        val host =
            url.removePrefix("https://").removePrefix("http://")
                .split('/', '?', '#').firstOrNull()?.ifBlank { null } ?: url
        val content = firstFieldContent(resultObj, stringOnly = true, "content", "text")
        val size = content?.length ?: resultJson.length
        val detail =
            buildJsonObject {
                put("url", url)
                put("host", host)
                put("size", size)
            }.toString()
        return ToolResultSummary(summary = "Read $host ($size chars)", detailJson = detail)
    }

    private fun summarizeArtifact(
        toolName: String,
        argumentsJson: String,
        resultJson: String,
    ): ToolResultSummary {
        val resultObj = parseObject(resultJson)
        val argsObj = parseObject(argumentsJson)
        val title =
            firstFieldContent(resultObj, stringOnly = true, "title")
                ?: firstFieldContent(argsObj, stringOnly = true, "title")
                ?: displayName(toolName)
        val id =
            firstFieldContent(resultObj, stringOnly = true, "artifact_id", "artifactId", "id")
                ?: firstFieldContent(argsObj, stringOnly = true, "artifact_id", "artifactId")
        val blocks =
            firstFieldContent(resultObj, stringOnly = false, "total_blocks", "block_count")?.toIntOrNull()
                ?: listOf(resultObj, argsObj).firstNotNullOfOrNull { obj ->
                    when (val element = obj?.get("blocks")) {
                        is JsonArray -> element.size
                        is JsonPrimitive -> element.content.toIntOrNull()
                        else -> null
                    }
                }
        val parts = mutableListOf("Document \"$title\"")
        id?.let { parts += "id $it" }
        blocks?.let { parts += "$it block${if (it == 1) "" else "s"}" }
        val detail =
            buildJsonObject {
                put("title", title)
                id?.let { put("artifactId", it) }
                blocks?.let { put("blocks", it) }
            }.toString()
        return ToolResultSummary(summary = parts.joinToString(" - "), detailJson = detail)
    }

    private fun summarizeMedia(
        toolName: String,
        argumentsJson: String,
        resultJson: String,
    ): ToolResultSummary {
        val parsed = MediaResultParser.parse(resultJson).parsedOrNull()
        val resultObj = parseObject(resultJson)
        val type =
            parsed?.types?.firstOrNull()
                ?: firstFieldContent(resultObj, stringOnly = true, "media_type")
                ?: toolName.removePrefix("generate_").ifBlank { "media" }
        val count =
            parsed?.uris?.size?.takeIf { it > 0 }
                ?: firstFieldContent(resultObj, stringOnly = false, "count")?.toIntOrNull() ?: 1
        val prompt =
            parsed?.prompts?.firstOrNull()
                ?: firstFieldContent(parseObject(argumentsJson), stringOnly = true, "prompt")
        val noun = if (count == 1) type else "$type x$count"
        val summary = prompt?.let { "Generated $noun: \"$it\"" } ?: "Generated $noun"
        val detail =
            buildJsonObject {
                put("type", type)
                put("count", count)
                prompt?.let { put("prompt", it) }
            }.toString()
        return ToolResultSummary(summary = summary, detailJson = detail)
    }

    internal fun displayName(toolName: String): String =
        ToolDefinition.fromName(toolName)?.displayName?.removeSuffix("...")?.trim()?.ifBlank { toolName }
            ?: toolName

    private fun parseObject(text: String): JsonObject? =
        try {
            json.parseToJsonElement(text).jsonObject
        } catch (_: Exception) {
            null
        }

    /**
     * Field reader over primitive values. With [stringOnly] the value must be
     * a JSON string, so numbers, booleans and nulls never render as display
     * text; without it the raw content is returned for numeric parsing.
     */
    private fun firstFieldContent(
        obj: JsonObject?,
        stringOnly: Boolean,
        vararg names: String,
    ): String? =
        names.firstNotNullOfOrNull { name ->
            (obj?.get(name) as? JsonPrimitive)
                ?.takeIf { primitive -> !stringOnly || primitive.isString }
                ?.content
                ?.takeIf { it.isNotBlank() }
        }
}
