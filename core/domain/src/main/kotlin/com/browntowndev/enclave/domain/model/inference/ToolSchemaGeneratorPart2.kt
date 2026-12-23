package com.browntowndev.enclave.domain.model.inference

import kotlinx.serialization.SerialName
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.reflect.KClass
import kotlin.reflect.KProperty
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.jvm.javaField
import kotlin.reflect.jvm.jvmErasure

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

internal fun generateProperties(klass: KClass<*>): Map<String, JsonElement> {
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
internal fun propertyName(prop: KProperty<*>): String =
    prop.findAnnotation<SerialName>()?.value
        ?: prop.javaField?.getAnnotation(SerialName::class.java)?.value
        ?: prop.name

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
internal fun generateSchemaForClass(klass: KClass<*>): JsonObject {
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
internal fun primitiveSchemaFor(
    klass: KClass<*>,
    type: String,
): JsonObject =
    buildJsonObject {
        put("type", type)
        putEnumValues(klass)
    }

/** Schema for a plain object class: generated properties plus its required list. */
internal fun objectSchemaFor(klass: KClass<*>): JsonObject =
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

internal fun getRequired(klass: KClass<*>): List<String> =
    propertiesInDeclarationOrder(klass)
        .filter { prop -> toolParamFor(klass, prop)?.required != false }
        .map { prop -> propertyName(prop) }

internal fun mapType(klass: KClass<*>): String =
    when (klass) {
        String::class -> "string"
        Int::class, Long::class -> "integer"
        Float::class, Double::class -> "number"
        Boolean::class -> "boolean"
        List::class -> "array"
        else -> if (klass.java.isEnum) "string" else "object"
    }
