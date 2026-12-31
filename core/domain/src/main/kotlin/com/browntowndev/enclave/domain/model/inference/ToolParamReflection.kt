package com.browntowndev.enclave.domain.model.inference

import kotlinx.serialization.SerialName
import kotlin.reflect.KClass
import kotlin.reflect.KProperty
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.jvm.javaField

/** Reflection over tool-parameter classes for [ToolSchemaGenerator]. */
internal object ToolParamReflection {
    fun toolParamFor(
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
    fun propertiesInDeclarationOrder(klass: KClass<*>): List<KProperty<*>> {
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

    /** Wire property name: `@SerialName` value when present, otherwise the declared name. */
    fun propertyName(prop: KProperty<*>): String =
        prop.findAnnotation<SerialName>()?.value
            ?: prop.javaField?.getAnnotation(SerialName::class.java)?.value
            ?: prop.name

    fun getRequired(klass: KClass<*>): List<String> =
        propertiesInDeclarationOrder(klass)
            .filter { prop -> toolParamFor(klass, prop)?.required != false }
            .map { prop -> propertyName(prop) }

    fun mapType(klass: KClass<*>): String =
        when (klass) {
            String::class -> "string"
            Int::class, Long::class -> "integer"
            Float::class, Double::class -> "number"
            Boolean::class -> "boolean"
            List::class -> "array"
            else -> if (klass.java.isEnum) "string" else "object"
        }
}
