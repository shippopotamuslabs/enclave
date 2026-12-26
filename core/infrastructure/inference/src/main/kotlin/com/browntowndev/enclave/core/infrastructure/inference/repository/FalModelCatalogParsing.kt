package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.media.ImageInputRequirement
import com.browntowndev.enclave.domain.model.media.ModelGenerationInputSchema
import com.browntowndev.enclave.domain.model.media.ModelGenerationOutputSchema
import com.browntowndev.enclave.domain.model.media.OutputMediaKind
import com.browntowndev.enclave.domain.model.media.OutputMediaUrlPath
import com.browntowndev.enclave.domain.model.media.ReferenceImageField
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Parses model descriptors returned by `providedFalModelCatalog` (ENC-1027).
 * Capabilities, tasks, input constraints, reference-image wire shapes, and
 * output media URL paths all come verbatim from the server's OpenAPI 3.0/3.1
 * derivation — never from model-id text heuristics.
 */
internal fun parseFalCatalogModels(text: String): List<DiscoveredApiModel> {
    val root =
        runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw ApiModelCatalogException(
                code = "malformed_response",
                message = "Malformed fal model catalog response.",
            )
    val rows = root["models"]?.jsonArray ?: return emptyList()
    return rows.mapNotNull { element ->
        val row = element as? JsonObject ?: return@mapNotNull null
        parseFalCatalogModel(row)
    }
}

private fun parseFalCatalogModel(row: JsonObject): DiscoveredApiModel? {
    val id = row["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
    val inputSchema = (row["inputSchema"] as? JsonObject)?.let(::parseFalInputSchema)
    val outputSchema = (row["outputSchema"] as? JsonObject)?.let(::parseFalOutputSchema)
    val tasks =
        (row["tasks"] as? JsonArray)
            ?.mapNotNull { element ->
                element.jsonPrimitive.contentOrNull?.let { raw ->
                    MediaTask.entries.firstOrNull { it.name == raw }
                }
            }?.toSet()
            .orEmpty()
    return DiscoveredApiModel(
        id = id,
        name = row["name"]?.jsonPrimitive?.contentOrNull,
        isChatCapable = false,
        isImageGenerationCapable = row["isImageGenerationCapable"]?.jsonPrimitive?.booleanOrNull ?: false,
        isVideoGenerationCapable = row["isVideoGenerationCapable"]?.jsonPrimitive?.booleanOrNull ?: false,
        isAudioGenerationCapable = row["isAudioGenerationCapable"]?.jsonPrimitive?.booleanOrNull ?: false,
        tasks = tasks,
        inputSchema = inputSchema,
        outputSchema = outputSchema,
    )
}

private fun parseFalInputSchema(obj: JsonObject): ModelGenerationInputSchema {
    val imageInput =
        obj["imageInput"]
            ?.jsonPrimitive
            ?.contentOrNull
            ?.let { raw -> ImageInputRequirement.entries.firstOrNull { it.name == raw } }
            ?: ImageInputRequirement.NONE
    val referenceImageField = (obj["referenceImageField"] as? JsonObject)?.let(::parseReferenceImageField)
    return ModelGenerationInputSchema(
        aspectRatioOptions = obj.stringList("aspectRatioOptions"),
        resolutionOptions = obj.stringList("resolutionOptions"),
        videoDurationSeconds = obj.intList("videoDurationSeconds"),
        videoDurationTokens = obj.stringList("videoDurationTokens"),
        numImagesRange = obj.intRange("numImagesRange"),
        musicDurationRange = obj.intRange("musicDurationRange"),
        musicTempoRange = obj.intRange("musicTempoRange"),
        imageInput = imageInput,
        referenceImageField = referenceImageField,
    )
}

private fun parseReferenceImageField(obj: JsonObject): ReferenceImageField? {
    val name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
    val nestedUrlObject = obj["nestedUrlObject"]?.jsonPrimitive?.booleanOrNull ?: false
    val isArray = obj["isArray"]?.jsonPrimitive?.booleanOrNull ?: false
    return ReferenceImageField(
        name = name,
        nestedUrlObject = nestedUrlObject,
        isArray = isArray,
    )
}

private fun parseFalOutputSchema(obj: JsonObject): ModelGenerationOutputSchema {
    val paths =
        (obj["mediaUrlPaths"] as? JsonArray)
            ?.mapNotNull { element ->
                val pathObj = element as? JsonObject ?: return@mapNotNull null
                val segments = pathObj.stringList("segments")
                if (segments.isEmpty()) return@mapNotNull null
                val kind =
                    pathObj["kind"]
                        ?.jsonPrimitive
                        ?.contentOrNull
                        ?.let { raw -> OutputMediaKind.entries.firstOrNull { it.name == raw } }
                        ?: OutputMediaKind.ANY
                val priority = pathObj["priority"]?.jsonPrimitive?.intOrNull ?: 0
                OutputMediaUrlPath(segments = segments, kind = kind, priority = priority)
            }.orEmpty()
    return ModelGenerationOutputSchema(mediaUrlPaths = paths)
}

private fun JsonObject.stringList(key: String): List<String> =
    (this[key] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()

private fun JsonObject.intList(key: String): List<Int> =
    (this[key] as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull }.orEmpty()

private fun JsonObject.intRange(key: String): IntRange? {
    val obj = this[key] as? JsonObject ?: return null
    val min = obj["min"]?.jsonPrimitive?.intOrNull ?: return null
    val max = obj["max"]?.jsonPrimitive?.intOrNull ?: return null
    return if (min <= max) min..max else null
}
