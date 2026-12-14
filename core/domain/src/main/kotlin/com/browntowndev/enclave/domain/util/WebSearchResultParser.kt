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

    sealed interface WebSearchParseOutcome {
        data class Parsed(
            val sources: List<WebSearchSource>,
        ) : WebSearchParseOutcome

        /** Blank input or valid JSON that is not a web/X search result shape. */
        data object NotThisFormat : WebSearchParseOutcome

        /** A search-shaped payload that fails to decode; partial sources are discarded. */
        data class Malformed(
            val reason: String,
        ) : WebSearchParseOutcome
    }

    /**
     * Parses the JSON result from a web search tool into a list of [WebSearchSource] objects.
     *
     * @param messageId The ID of the assistant message these sources should be associated with.
     * @param resultJson The raw JSON string returned by the web search tool.
     */
    fun parse(
        messageId: MessageId,
        resultJson: String,
    ): WebSearchParseOutcome {
        if (resultJson.isBlank()) return WebSearchParseOutcome.NotThisFormat
        val sources = mutableListOf<WebSearchSource>()
        return try {
            val jsonElement = json.parseToJsonElement(resultJson)

            when (jsonElement) {
                is JsonArray -> {
                    // Handle X search result (JsonArray of posts)
                    jsonElement.forEach { post ->
                        val postObj = post.jsonObject
                        val content =
                            postObj["text"]?.jsonPrimitive?.content
                                ?: postObj["content"]?.jsonPrimitive?.content
                        val url = postObj["url"]?.jsonPrimitive?.content
                        val title =
                            postObj["user_name"]?.jsonPrimitive?.content
                                ?: postObj["username"]?.jsonPrimitive?.content
                                ?: "X Post"

                        if (!content.isNullOrBlank() && !url.isNullOrBlank()) {
                            sources.add(
                                WebSearchSource(
                                    messageId = messageId,
                                    title = title,
                                    url = url,
                                    content = content,
                                    score = postObj["impact_score"]?.jsonPrimitive?.double ?: 1.0,
                                ),
                            )
                        }
                    }
                    WebSearchParseOutcome.Parsed(sources)
                }

                is JsonObject -> {
                    // Handle standard web search format (Tavily/Exa/Google) or X thread response.
                    // Some formats carry results in "results" or "data".
                    val results = jsonElement["results"]?.jsonArray ?: jsonElement["data"]?.jsonArray
                    if (results == null) {
                        WebSearchParseOutcome.NotThisFormat
                    } else {
                        results.forEach { itemElement ->
                            val item = itemElement.jsonObject
                            val content =
                                item["text"]?.jsonPrimitive?.content
                                    ?: item["content"]?.jsonPrimitive?.content
                            val url = item["url"]?.jsonPrimitive?.content
                            val title =
                                item["user_name"]?.jsonPrimitive?.content
                                    ?: item["username"]?.jsonPrimitive?.content
                                    ?: item["title"]?.jsonPrimitive?.content
                                    ?: "Source"
                            val score =
                                item["impact_score"]?.jsonPrimitive?.double
                                    ?: item["score"]?.jsonPrimitive?.double
                                    ?: 0.0

                            if (!url.isNullOrBlank() && !content.isNullOrBlank()) {
                                sources.add(
                                    WebSearchSource(
                                        messageId = messageId,
                                        title = title,
                                        url = url,
                                        content = content,
                                        score = score,
                                    ),
                                )
                            }
                        }
                        WebSearchParseOutcome.Parsed(sources)
                    }
                }

                else -> WebSearchParseOutcome.NotThisFormat
            }
        } catch (_: Exception) {
            WebSearchParseOutcome.Malformed("invalid search result payload")
        }
    }
}
