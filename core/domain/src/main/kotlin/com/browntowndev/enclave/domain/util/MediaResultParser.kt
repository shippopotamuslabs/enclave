package com.browntowndev.enclave.domain.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

object MediaResultParser {
    private val json = Json { ignoreUnknownKeys = true }

    data class MediaResult(
        val uris: List<String>,
        val ids: List<String>,
        val types: List<String>,
        val prompts: List<String>,
    )


    private val mediaKeys =
        setOf("asset_uris", "asset_ids", "asset_types", "media_type", "asset_prompts", "prompt")

    /**
     * Parses the JSON result from a media generation tool.
     *
     * @param resultJson The raw JSON string returned by the tool.
     */
    fun parse(resultJson: String): ParseOutcome<MediaResult> {
        if (resultJson.isBlank()) return ParseOutcome.NotThisFormat
        val jsonObject =
            try {
                json.parseToJsonElement(resultJson) as? JsonObject
            } catch (_: Exception) {
                return ParseOutcome.Malformed("invalid JSON payload")
            } ?: return ParseOutcome.NotThisFormat
        if (jsonObject.keys.none { it in mediaKeys }) return ParseOutcome.NotThisFormat
        return try {
            val uris = jsonObject["asset_uris"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
            val ids = jsonObject["asset_ids"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
            val types =
                jsonObject["asset_types"]?.jsonArray?.map { it.jsonPrimitive.content }
                    ?: listOfNotNull(jsonObject["media_type"]?.jsonPrimitive?.content)
            val prompts =
                jsonObject["asset_prompts"]?.jsonArray?.map { it.jsonPrimitive.content }
                    ?: listOfNotNull(jsonObject["prompt"]?.jsonPrimitive?.content)
            ParseOutcome.Parsed(MediaResult(uris, ids, types, prompts))
        } catch (_: Exception) {
            ParseOutcome.Malformed("media fields have unexpected shape")
        }
    }
}
