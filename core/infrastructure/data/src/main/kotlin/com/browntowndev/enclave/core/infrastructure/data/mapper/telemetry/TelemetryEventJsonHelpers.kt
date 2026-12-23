package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal val telemetryJson =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

internal fun JsonObject.string(key: String): String = get(key)?.jsonPrimitive?.contentOrNull.orEmpty()

internal fun JsonObject.long(key: String): Long = get(key)?.jsonPrimitive?.content?.toLong() ?: 0L

internal fun JsonObject.intOrNull(key: String): Int? = get(key)?.jsonPrimitive?.content?.toIntOrNull()

internal fun JsonObject.double(key: String): Double = get(key)?.jsonPrimitive?.content?.toDouble() ?: 0.0

internal fun JsonObject.boolean(key: String): Boolean = get(key)?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false

internal fun JsonObject.longOrNull(key: String): Long? = get(key)?.jsonPrimitive?.content?.toLongOrNull()

internal fun JsonObject.booleanOrNull(key: String): Boolean? = get(key)?.jsonPrimitive?.content?.toBooleanStrictOrNull()
