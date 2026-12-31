package com.browntowndev.enclave.domain.model.inference

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.reflect.KClass
import kotlin.reflect.KProperty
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
    when (ToolParamReflection.mapType(propClass)) {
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
            ToolSchemaClassSchema.generateSchemaForClass(itemTypeArg).forEach { (key, value) -> put(key, value) }
        }
    }
}

/** Inlines the object schema generated for [klass] into this builder. */
internal fun JsonObjectBuilder.putObjectSchema(klass: KClass<*>) {
    ToolSchemaClassSchema.generateSchemaForClass(klass).forEach { (key, value) -> put(key, value) }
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
