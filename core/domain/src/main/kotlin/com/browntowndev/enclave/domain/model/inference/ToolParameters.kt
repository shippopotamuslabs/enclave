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
import kotlinx.serialization.json.JsonObjectBuilder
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
            properties[propertyName(prop)] =
                buildJsonObject {
                    putDescriptionIfPresent(toolParamFor(klass, prop))
                    putTypeSchema(
                        prop = prop,
                        propClass = prop.returnType.jvmErasure,
                    )
                }
        }
        return properties
    }

    /** Wire property name: `@SerialName` value when present, otherwise the declared name. */
    private fun propertyName(prop: KProperty<*>): String =
        prop.findAnnotation<SerialName>()?.value
            ?: prop.javaField?.getAnnotation(SerialName::class.java)?.value
            ?: prop.name

    /** Adds the `@ToolParam` description when the parameter declares a non-blank one. */
    private fun JsonObjectBuilder.putDescriptionIfPresent(toolParam: ToolParam?) {
        if (toolParam != null && toolParam.description.isNotBlank()) {
            put("description", toolParam.description)
        }
    }

    /** Adds the JSON-Schema shape for [prop] under its mapped [propClass] type. */
    private fun JsonObjectBuilder.putTypeSchema(
        prop: KProperty<*>,
        propClass: KClass<*>,
    ) {
        when (mapType(propClass)) {
            "array" -> putArraySchema(prop)
            "string" -> {
                put("type", "string")
                putEnumValues(propClass)
            }

            "integer" -> put("type", "integer")
            "number" -> put("type", "number")
            "boolean" -> put("type", "boolean")
            "object" -> putObjectSchema(propClass)
        }
    }

    /** Adds the array shape, including the item schema when the element type is known. */
    private fun JsonObjectBuilder.putArraySchema(prop: KProperty<*>) {
        put("type", "array")
        val itemTypeArg =
            prop.returnType.arguments
                .firstOrNull()
                ?.type
                ?.jvmErasure
        if (itemTypeArg != null) {
            putJsonObject("items") {
                generateSchemaForClass(itemTypeArg).forEach { (key, value) -> put(key, value) }
            }
        }
    }

    /** Inlines the object schema generated for [klass] into this builder. */
    private fun JsonObjectBuilder.putObjectSchema(klass: KClass<*>) {
        generateSchemaForClass(klass).forEach { (key, value) -> put(key, value) }
    }

    /** Adds the enum value list when [klass] is an enum type. */
    private fun JsonObjectBuilder.putEnumValues(klass: KClass<*>) {
        if (klass.java.isEnum) {
            putJsonArray("enum") {
                klass.java.enumConstants?.forEach { enumValue ->
                    add(JsonPrimitive(enumValue.toString()))
                }
            }
        }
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
            return primitiveSchemaFor(
                klass = klass,
                type = type,
            )
        }
        if (klass.isSealed) {
            return sealedSchemaFor(klass)
        }
        return objectSchemaFor(klass)
    }

    /** Schema for a primitive-typed class: its JSON type plus enum values when applicable. */
    private fun primitiveSchemaFor(
        klass: KClass<*>,
        type: String,
    ): JsonObject =
        buildJsonObject {
            put("type", type)
            putEnumValues(klass)
        }

    /** Schema for a plain object class: generated properties plus its required list. */
    private fun objectSchemaFor(klass: KClass<*>): JsonObject =
        buildJsonObject {
            put("type", "object")
            put("properties", JsonObject(generateProperties(klass)))
            val req = getRequired(klass)
            if (req.isNotEmpty()) {
                putJsonArray("required") {
                    req.forEach { add(JsonPrimitive(it)) }
                }
            }
        }

    /** Schema for a sealed class: one object variant per subclass, tagged by discriminator. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private fun sealedSchemaFor(klass: KClass<*>): JsonObject {
        val discriminator =
            klass.findAnnotation<JsonClassDiscriminator>()?.discriminator ?: "type"
        return buildJsonObject {
            putJsonArray("oneOf") {
                klass.sealedSubclasses.forEach { subclass ->
                    add(
                        sealedSubclassSchema(
                            subclass = subclass,
                            discriminator = discriminator,
                        ),
                    )
                }
            }
        }
    }

    /** One sealed-variant object schema, with the discriminator injected as a required enum. */
    private fun sealedSubclassSchema(
        subclass: KClass<*>,
        discriminator: String,
    ): JsonObject =
        buildJsonObject {
            put("type", "object")
            val subProperties = generateProperties(subclass).toMutableMap()
            subProperties[discriminator] = discriminatorProperty(serialNameFor(subclass))
            put("properties", JsonObject(subProperties))
            val req = getRequired(subclass).toMutableList()
            if (!req.contains(discriminator)) req.add(discriminator)
            putJsonArray("required") {
                req.forEach { add(JsonPrimitive(it)) }
            }
        }

    /** Discriminator property schema pinning the variant to a single serial-name value. */
    private fun discriminatorProperty(serialName: String): JsonObject =
        buildJsonObject {
            put("type", "string")
            putJsonArray("enum") { add(JsonPrimitive(serialName)) }
        }

    /** Variant serial name: `@SerialName` value, falling back to the class simple name. */
    private fun serialNameFor(subclass: KClass<*>): String =
        subclass.findAnnotation<SerialName>()?.value
            ?: subclass.simpleName
            ?: ""

    private fun getRequired(klass: KClass<*>): List<String> =
        propertiesInDeclarationOrder(klass)
            .filter { prop -> toolParamFor(klass, prop)?.required != false }
            .map { prop -> propertyName(prop) }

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
