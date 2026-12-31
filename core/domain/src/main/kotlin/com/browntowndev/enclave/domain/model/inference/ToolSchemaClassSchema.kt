package com.browntowndev.enclave.domain.model.inference

import kotlinx.serialization.SerialName
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.reflect.KClass
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.jvm.jvmErasure

/** Class-level JSON schemas for [ToolSchemaGenerator]. */
internal object ToolSchemaClassSchema {
    fun generateProperties(klass: KClass<*>): Map<String, kotlinx.serialization.json.JsonElement> {
        val properties = mutableMapOf<String, kotlinx.serialization.json.JsonElement>()
        ToolParamReflection.propertiesInDeclarationOrder(klass).forEach { prop ->
            properties[ToolParamReflection.propertyName(prop)] =
                buildJsonObject {
                    putDescriptionIfPresent(ToolParamReflection.toolParamFor(klass, prop))
                    putTypeSchema(
                        prop = prop,
                        propClass = prop.returnType.jvmErasure,
                    )
                }
        }
        return properties
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    fun generateSchemaForClass(klass: KClass<*>): JsonObject {
        // JsonElement is a sealed type whose concrete classes (e.g. JsonObject) expose
        // properties typed as JsonElement again, which would recurse until stack overflow.
        if (klass == JsonElement::class || klass == JsonObject::class || klass == JsonArray::class) {
            return buildJsonObject { put("type", "object") }
        }
        val type = ToolParamReflection.mapType(klass)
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
    fun primitiveSchemaFor(
        klass: KClass<*>,
        type: String,
    ): JsonObject =
        buildJsonObject {
            put("type", type)
            putEnumValues(klass)
        }

    /** Schema for a plain object class: generated properties plus its required list. */
    fun objectSchemaFor(klass: KClass<*>): JsonObject =
        buildJsonObject {
            put("type", "object")
            put("properties", JsonObject(generateProperties(klass)))
            val req = ToolParamReflection.getRequired(klass)
            if (req.isNotEmpty()) {
                putJsonArray("required") {
                    req.forEach { add(JsonPrimitive(it)) }
                }
            }
        }

    /** Schema for a sealed class: one object variant per subclass, tagged by discriminator. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    fun sealedSchemaFor(klass: KClass<*>): JsonObject {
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
    fun sealedSubclassSchema(
        subclass: KClass<*>,
        discriminator: String,
    ): JsonObject =
        buildJsonObject {
            put("type", "object")
            val subProperties = generateProperties(subclass).toMutableMap()
            subProperties[discriminator] = discriminatorProperty(serialNameFor(subclass))
            put("properties", JsonObject(subProperties))
            val req = ToolParamReflection.getRequired(subclass).toMutableList()
            if (!req.contains(discriminator)) req.add(discriminator)
            putJsonArray("required") {
                req.forEach { add(JsonPrimitive(it)) }
            }
        }

    /** Discriminator property schema pinning the variant to a single serial-name value. */
    fun discriminatorProperty(serialName: String): JsonObject =
        buildJsonObject {
            put("type", "string")
            putJsonArray("enum") { add(JsonPrimitive(serialName)) }
        }

    /** Variant serial name: `@SerialName` value, falling back to the class simple name. */
    fun serialNameFor(subclass: KClass<*>): String =
        subclass.findAnnotation<SerialName>()?.value
            ?: subclass.simpleName
            ?: ""
}
