package com.browntowndev.enclave.domain.model.inference

import kotlinx.serialization.SerialName
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.reflect.KClass
import kotlin.reflect.KProperty
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.jvm.javaField
import kotlin.reflect.jvm.jvmErasure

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
        ToolSchema(JsonObject(generateProperties(klass)), getRequired(klass))

    internal fun toolParamFor(
        klass: KClass<*>,
        prop: KProperty<*>,
    ): ToolParam? =
        prop.findAnnotation<ToolParam>()
            ?: prop.javaField?.getAnnotation(ToolParam::class.java)
            ?: klass.primaryConstructor
                ?.parameters
                ?.firstOrNull { it.name == prop.name }
                ?.findAnnotation<ToolParam>()

    /**
     * Properties in primary-constructor declaration order (ENC-701: canonical
     * tool shapes are derived from generated schema property order, so the
     * order must be declaration order, not reflection iteration order).
     * Body properties not backed by a constructor parameter follow in
     * reflection order.
     */
    internal fun propertiesInDeclarationOrder(klass: KClass<*>): List<KProperty<*>> {
        val byName = klass.memberProperties.associateBy { it.name }
        val ordered = mutableListOf<KProperty<*>>()
        klass.primaryConstructor?.parameters?.forEach { param ->
            byName[param.name]?.let { ordered.add(it) }
        }
        klass.memberProperties.forEach { prop ->
            if (prop !in ordered) ordered.add(prop)
        }
        return ordered
    }

    private fun generateProperties(klass: KClass<*>): Map<String, JsonElement> {
        val properties = mutableMapOf<String, JsonElement>()
        propertiesInDeclarationOrder(klass).forEach { prop ->
            val toolParam = toolParamFor(klass, prop)
            val name =
                prop.findAnnotation<SerialName>()?.value
                    ?: prop.javaField?.getAnnotation(SerialName::class.java)?.value
                    ?: prop.name

            properties[name] =
                buildJsonObject {
                    val propClass = prop.returnType.jvmErasure
                    val type = mapType(propClass)

                    if (toolParam != null && toolParam.description.isNotBlank()) {
                        put("description", toolParam.description)
                    }

                    when (type) {
                        "array" -> {
                            put("type", "array")
                            val itemTypeArg =
                                prop.returnType.arguments
                                    .firstOrNull()
                                    ?.type
                                    ?.jvmErasure
                            if (itemTypeArg != null) {
                                putJsonObject("items") {
                                    val itemSchema = generateSchemaForClass(itemTypeArg)
                                    itemSchema.forEach { (key, value) -> put(key, value) }
                                }
                            }
                        }
                        "string" -> {
                            put("type", "string")
                            if (propClass.java.isEnum) {
                                putJsonArray("enum") {
                                    propClass.java.enumConstants?.forEach { enumValue ->
                                        add(JsonPrimitive(enumValue.toString()))
                                    }
                                }
                            }
                        }
                        "integer" -> put("type", "integer")
                        "number" -> put("type", "number")
                        "boolean" -> put("type", "boolean")
                        "object" -> {
                            val objSchema = generateSchemaForClass(propClass)
                            objSchema.forEach { (key, value) -> put(key, value) }
                        }
                    }
                }
        }
        return properties
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private fun generateSchemaForClass(klass: KClass<*>): JsonObject {
        // JsonElement is a sealed type whose concrete classes (e.g. JsonObject) expose
        // properties typed as JsonElement again, which would recurse until stack overflow.
        if (klass == JsonElement::class || klass == JsonObject::class || klass == JsonArray::class) {
            return buildJsonObject { put("type", "object") }
        }
        val type = mapType(klass)
        if (type != "object" && type != "array") {
            return buildJsonObject {
                put("type", type)
                if (klass.java.isEnum) {
                    putJsonArray("enum") {
                        klass.java.enumConstants?.forEach { enumValue ->
                            add(JsonPrimitive(enumValue.toString()))
                        }
                    }
                }
            }
        }
        if (klass.isSealed) {
            val discriminator = klass.findAnnotation<JsonClassDiscriminator>()?.discriminator ?: "type"
            return buildJsonObject {
                putJsonArray("oneOf") {
                    klass.sealedSubclasses.forEach { subclass ->
                        add(
                            buildJsonObject {
                                put("type", "object")
                                val subProperties = generateProperties(subclass).toMutableMap()

                                // Add discriminator
                                val serialName =
                                    subclass.findAnnotation<SerialName>()?.value
                                        ?: subclass.simpleName ?: ""

                                subProperties[discriminator] =
                                    buildJsonObject {
                                        put("type", "string")
                                        putJsonArray("enum") { add(JsonPrimitive(serialName)) }
                                    }

                                put("properties", JsonObject(subProperties))
                                val req = getRequired(subclass).toMutableList()
                                if (!req.contains(discriminator)) req.add(discriminator)
                                putJsonArray("required") {
                                    req.forEach { add(JsonPrimitive(it)) }
                                }
                            },
                        )
                    }
                }
            }
        } else {
            return buildJsonObject {
                put("type", "object")
                put("properties", JsonObject(generateProperties(klass)))
                val req = getRequired(klass)
                if (req.isNotEmpty()) {
                    putJsonArray("required") {
                        req.forEach { add(JsonPrimitive(it)) }
                    }
                }
            }
        }
    }

    private fun getRequired(klass: KClass<*>): List<String> =
        propertiesInDeclarationOrder(klass)
            .filter { prop ->
                val toolParam = toolParamFor(klass, prop)
                toolParam?.required != false
            }.map { prop ->
                prop.findAnnotation<SerialName>()?.value
                    ?: prop.javaField?.getAnnotation(SerialName::class.java)?.value
                    ?: prop.name
            }

    private fun mapType(klass: KClass<*>): String =
        when (klass) {
            String::class -> "string"
            Int::class, Long::class -> "integer"
            Float::class, Double::class -> "number"
            Boolean::class -> "boolean"
            List::class -> "array"
            else -> if (klass.java.isEnum) "string" else "object"
        }
}
