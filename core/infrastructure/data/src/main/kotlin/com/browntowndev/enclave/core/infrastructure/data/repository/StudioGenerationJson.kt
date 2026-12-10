package com.browntowndev.enclave.core.infrastructure.data.repository

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Insertion-ordered JSON object whose [toString] matches Android `org.json.JSONObject`
 * (compact, slash escaping, [numberToString] trailing-zero shaving).
 */
internal class OrgJsonObject {
    private val entries = LinkedHashMap<String, Any>()

    fun put(
        key: String,
        value: Any,
    ): OrgJsonObject {
        entries[key] = value
        return this
    }

    override fun toString(): String = buildString { writeObject(this@OrgJsonObject, this) }

    private companion object {
        fun writeObject(
            obj: OrgJsonObject,
            out: StringBuilder,
        ) {
            out.append('{')
            var first = true
            for ((key, value) in obj.entries) {
                if (!first) out.append(',')
                first = false
                writeString(key, out)
                out.append(':')
                writeValue(value, out)
            }
            out.append('}')
        }

        fun writeValue(
            value: Any,
            out: StringBuilder,
        ) {
            when (value) {
                is OrgJsonObject -> writeObject(value, out)
                is String -> writeString(value, out)
                is Boolean -> out.append(value)
                is Number -> out.append(numberToString(value))
                else -> writeString(value.toString(), out)
            }
        }

        /**
         * Android `org.json.JSONObject.numberToString`: `Number.toString()`, then drop a
         * trailing fraction of zeros when the text is a plain decimal.
         */
        fun numberToString(number: Number): String {
            val raw = number.toString()
            if ('.' !in raw || 'e' in raw || 'E' in raw) return raw
            var text = raw
            while (text.endsWith('0')) {
                text = text.dropLast(1)
            }
            if (text.endsWith('.')) {
                text = text.dropLast(1)
            }
            return text
        }

        fun writeString(
            value: String,
            out: StringBuilder,
        ) {
            out.append('"')
            value.forEach { char ->
                when (char) {
                    '"', '\\', '/' -> out.append('\\').append(char)
                    '\t' -> out.append("\\t")
                    '\b' -> out.append("\\b")
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\u000C' -> out.append("\\f")
                    else -> {
                        if (char <= '\u001F') {
                            out.append("\\u")
                            out.append(char.code.toString(16).padStart(4, '0'))
                        } else {
                            out.append(char)
                        }
                    }
                }
            }
            out.append('"')
        }
    }
}

/** Read-side view with `org.json.JSONObject` opt/get defaults. */
internal class JsonLookup(
    private val element: JsonObject,
) {
    fun getString(key: String): String {
        val value = element[key]
        require(value != null) { "Missing $key" }
        require(value !is JsonNull) { "Null $key" }
        return value.jsonPrimitive.content
    }

    fun optString(
        key: String,
        fallback: String = "",
    ): String {
        val value = element[key] ?: return fallback
        if (value is JsonNull) return fallback
        return value.jsonPrimitive.content
    }

    fun optInt(
        key: String,
        fallback: Int,
    ): Int {
        val value = element[key] ?: return fallback
        if (value !is JsonPrimitive || value is JsonNull) return fallback
        return value.intOrNull ?: value.doubleOrNull?.toInt() ?: fallback
    }

    fun optDouble(
        key: String,
        fallback: Double = Double.NaN,
    ): Double {
        val value = element[key] ?: return fallback
        if (value !is JsonPrimitive || value is JsonNull) return fallback
        return value.doubleOrNull ?: fallback
    }

    fun optBoolean(
        key: String,
        fallback: Boolean,
    ): Boolean {
        val value = element[key] ?: return fallback
        if (value !is JsonPrimitive || value is JsonNull) return fallback
        return value.booleanOrNull ?: fallback
    }

    fun optObject(key: String): JsonLookup? {
        val value = element[key] ?: return null
        return if (value is JsonObject) JsonLookup(value) else null
    }

    companion object {
        private val parser = Json { ignoreUnknownKeys = true }

        fun parse(raw: String): JsonLookup = JsonLookup(parser.parseToJsonElement(raw).jsonObject)
    }
}
