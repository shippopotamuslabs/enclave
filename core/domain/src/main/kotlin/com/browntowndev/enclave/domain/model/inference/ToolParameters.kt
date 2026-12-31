package com.browntowndev.enclave.domain.model.inference

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.reflect.KClass

/**
 * Marker interface for tool parameters.
 */
interface ToolParameters {
    companion object {
        /**
         * Extracts top-level argument hints from a [ToolSchema]. Nested object schemas,
         * `oneOf`, `anyOf`, and `definitions` are intentionally excluded — the catalog
         * stays compact while full schemas are returned by the discovery tool on activation.
         */
        fun extractArgumentHints(schema: ToolSchema): Pair<List<ToolArgumentHint>, List<ToolArgumentHint>> {
            val required = mutableListOf<ToolArgumentHint>()
            val optional = mutableListOf<ToolArgumentHint>()
            schema.properties.forEach { (name, element) ->
                val obj = element as? JsonObject ?: return@forEach
                val rawType = obj["type"]
                val type =
                    when (rawType) {
                        is JsonPrimitive -> rawType.content
                        is JsonArray ->
                            rawType
                                .mapNotNull { (it as? JsonPrimitive)?.content }
                                .firstOrNull { it != "null" }
                                ?: "string"
                        else -> "string"
                    }
                val repeated = type == "array"
                val hint = ToolArgumentHint(name = name, type = type, repeated = repeated)
                if (schema.required.contains(name)) {
                    required += hint
                } else {
                    optional += hint
                }
            }
            return required to optional
        }
    }
}

data class SearchToolsParams(
    @ToolParam(
        description =
            "Executable action to enable, e.g. 'generate an image' or 'search past conversations'. " +
                "Never a fact, question, topic, or web-search query.",
    )
    val capability: String,
    @ToolParam(description = "Maximum number of matches to return.")
    val limit: Int? = null,
) : ToolParameters

data class ReadContextReferenceParams(
    @ToolParam(description = "The ID of the context reference to retrieve.")
    val reference_id: String,
) : ToolParameters

/**
 * Annotation to provide descriptions for tool parameters.
 */
@Target(AnnotationTarget.PROPERTY, AnnotationTarget.FIELD, AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
annotation class ToolParam(
    val description: String = "",
    val required: Boolean = true,
)

data class ToolSchema(
    val properties: JsonObject,
    val required: List<String>,
    val fullSchemaOverride: JsonObject? = null,
) {
    fun toJsonObject(): JsonObject =
        fullSchemaOverride ?: buildJsonObject {
            put("type", "object")
            put("properties", properties)
            if (required.isNotEmpty()) {
                putJsonArray("required") {
                    required.forEach { add(JsonPrimitive(it)) }
                }
            }
        }

    override fun toString(): String = toJsonObject().toString()

    companion object {
        fun fromFullSchema(json: String): ToolSchema {
            val jsonObject =
                kotlinx.serialization.json.Json
                    .parseToJsonElement(json) as JsonObject
            return ToolSchema(
                properties = (jsonObject["properties"] ?: buildJsonObject { }) as JsonObject,
                required = (jsonObject["required"] as? JsonArray)?.map { it.jsonPrimitive.content } ?: emptyList(),
                fullSchemaOverride = jsonObject,
            )
        }
    }
}

/**
 * Declared JSON Schema type of a property object.
 *
 * Reads `type` (a string, or a nullable union such as `["string", "null"]`),
 * then `oneOf` / `anyOf`. A branch that declares no type is skipped. Returns
 * null when nothing declares a type, including a JSON null `type`. Callers
 * that need a wire default apply `?: "string"`.
 */
fun JsonObject.resolveSchemaPropertyType(): String? {
    val typeElement = this["type"]
    return when (typeElement) {
        is JsonPrimitive -> typeElement.contentOrNull
        is JsonArray -> typeElement.firstNonNullSchemaType()
        else ->
            this["oneOf"]?.jsonArray?.firstCompositeSchemaType()
                ?: this["anyOf"]?.jsonArray?.firstCompositeSchemaType()
    }
}

private fun JsonArray.firstNonNullSchemaType(): String? =
    mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.firstOrNull { it != "null" }

private fun JsonArray.firstCompositeSchemaType(): String? =
    firstNotNullOfOrNull { candidate ->
        when (candidate) {
            is JsonObject -> candidate.resolveSchemaPropertyType()
            is JsonPrimitive -> candidate.contentOrNull?.takeIf { it != "null" }
            else -> null
        }
    }

object ToolSchemaGenerator {
    fun <T : ToolParameters> generateSchema(klass: KClass<T>): ToolSchema =
        ToolSchema(
            JsonObject(ToolSchemaClassSchema.generateProperties(klass)),
            ToolParamReflection.getRequired(klass),
        )
}
