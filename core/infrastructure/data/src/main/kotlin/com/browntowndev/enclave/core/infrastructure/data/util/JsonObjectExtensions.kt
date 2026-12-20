package com.browntowndev.enclave.core.infrastructure.data.util

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The string value for [key], or null when the key is missing, JSON null, or
 * holds a non-primitive (object/array) value (ENC-791).
 *
 * Single home for the four copies that lived in the profile parsers and the
 * telemetry mapper. The telemetry copy used `jsonPrimitive` and threw on
 * nested object/array values; the parser copies' safe-cast behavior wins, so
 * a malformed payload field now decodes as null instead of throwing.
 */
internal fun JsonObject.stringOrNull(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
