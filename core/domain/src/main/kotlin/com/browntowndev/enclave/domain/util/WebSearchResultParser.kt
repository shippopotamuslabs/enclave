package com.browntowndev.enclave.domain.util

import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object WebSearchResultParser {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Parses the JSON result from a web search tool into a list of [WebSearchSource] objects.
     *
     * @param messageId The ID of the assistant message these sources should be associated with.
     * @param resultJson The raw JSON string returned by the web search tool.
     */
    fun parse(
        messageId: MessageId,
        resultJson: String,
    ): ParseOutcome<List<WebSearchSource>> {
        if (resultJson.isBlank()) return ParseOutcome.NotThisFormat
        return try {
            when (val jsonElement = json.parseToJsonElement(resultJson)) {
                // Handle X search result (JsonArray of posts)
                is JsonArray -> ParseOutcome.Parsed(parsePostArray(messageId, jsonElement))
                // Handle standard web search format (Tavily/Exa/Google) or X thread response.
                is JsonObject -> parseResultsObject(messageId, jsonElement)
                else -> ParseOutcome.NotThisFormat
            }
        } catch (_: Exception) {
            ParseOutcome.Malformed("invalid search result payload")
        }
    }

    private fun parsePostArray(
        messageId: MessageId,
        posts: JsonArray,
    ): List<WebSearchSource> = posts.mapNotNull { post -> postToSource(messageId, post.jsonObject) }

    private fun postToSource(
        messageId: MessageId,
        postObj: JsonObject,
    ): WebSearchSource? {
        val content = postObj.contentText()
        val url = postObj.stringField("url")
        val title =
            postObj.stringField("user_name")
                ?: postObj.stringField("username")
                ?: "X Post"
        if (content.isNullOrBlank() || url.isNullOrBlank()) return null
        return WebSearchSource(
            messageId = messageId,
            title = title,
            url = url,
            content = content,
            score = postObj.doubleField("impact_score") ?: 1.0,
        )
    }

    private fun parseResultsObject(
        messageId: MessageId,
        root: JsonObject,
    ): ParseOutcome<List<WebSearchSource>> {
        // Some formats carry results in "results" or "data".
        val results = root["results"]?.jsonArray ?: root["data"]?.jsonArray ?: return ParseOutcome.NotThisFormat
        return ParseOutcome.Parsed(
            results.mapNotNull { itemElement -> resultToSource(messageId, itemElement.jsonObject) },
        )
    }

    private fun resultToSource(
        messageId: MessageId,
        item: JsonObject,
    ): WebSearchSource? {
        val content = item.contentText()
        val url = item.stringField("url")
        val title =
            item.stringField("user_name")
                ?: item.stringField("username")
                ?: item.stringField("title")
                ?: "Source"
        val score =
            item.doubleField("impact_score")
                ?: item.doubleField("score")
                ?: 0.0
        if (url.isNullOrBlank() || content.isNullOrBlank()) return null
        return WebSearchSource(
            messageId = messageId,
            title = title,
            url = url,
            content = content,
            score = score,
        )
    }

    private fun JsonObject.stringField(name: String): String? = this[name]?.jsonPrimitive?.content

    private fun JsonObject.doubleField(name: String): Double? = this[name]?.jsonPrimitive?.double

    private fun JsonObject.contentText(): String? = stringField("text") ?: stringField("content")
}
