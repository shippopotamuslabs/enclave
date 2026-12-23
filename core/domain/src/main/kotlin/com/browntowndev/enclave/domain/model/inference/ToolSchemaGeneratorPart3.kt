package com.browntowndev.enclave.domain.model.inference

import kotlinx.serialization.SerialName
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.reflect.KClass
import kotlin.reflect.KProperty
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.jvm.jvmErasure

/** Adds the `@ToolParam` description when the parameter declares a non-blank one. */
internal fun JsonObjectBuilder.putDescriptionIfPresent(toolParam: ToolParam?) {
    if (toolParam != null && toolParam.description.isNotBlank()) {
        put("description", toolParam.description)
    }
}

/** Adds the JSON-Schema shape for [prop] under its mapped [propClass] type. */
internal fun JsonObjectBuilder.putTypeSchema(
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
internal fun JsonObjectBuilder.putArraySchema(prop: KProperty<*>) {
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
internal fun JsonObjectBuilder.putObjectSchema(klass: KClass<*>) {
    generateSchemaForClass(klass).forEach { (key, value) -> put(key, value) }
}

/** Adds the enum value list when [klass] is an enum type. */
internal fun JsonObjectBuilder.putEnumValues(klass: KClass<*>) {
    if (klass.java.isEnum) {
        putJsonArray("enum") {
            klass.java.enumConstants?.forEach { enumValue ->
                add(JsonPrimitive(enumValue.toString()))
            }
        }
    }
}

/** Schema for a sealed class: one object variant per subclass, tagged by discriminator. */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
internal fun sealedSchemaFor(klass: KClass<*>): JsonObject {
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
internal fun sealedSubclassSchema(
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
internal fun discriminatorProperty(serialName: String): JsonObject =
    buildJsonObject {
        put("type", "string")
        putJsonArray("enum") { add(JsonPrimitive(serialName)) }
    }

/** Variant serial name: `@SerialName` value, falling back to the class simple name. */
internal fun serialNameFor(subclass: KClass<*>): String =
    subclass.findAnnotation<SerialName>()?.value
        ?: subclass.simpleName
        ?: ""
