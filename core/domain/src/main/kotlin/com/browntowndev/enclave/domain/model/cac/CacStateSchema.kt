package com.browntowndev.enclave.domain.model.cac

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Declared JSON value kinds for one living-document state key (CAC-100). */
enum class CacStateKeyType {
    STRING,
    NUMBER,
    BOOLEAN,
    ARRAY,
    OBJECT,
}

/** One declared state key: its JSON type and optional declared default. */
data class CacStateKeySchema(
    val type: CacStateKeyType,
    val defaultValue: JsonElement? = null,
    val hasDefault: Boolean = false,
)

/** Parsed `data-cac-state-schema` block: version plus per-key declarations. */
data class CacStateSchema(
    val version: Int,
    val keys: Map<String, CacStateKeySchema>,
)

/** Why a schema block could not be accepted. */
enum class CacStateSchemaFailure {
    MULTIPLE_BLOCKS,
    MALFORMED_JSON,
    INVALID_SHAPE,
    UNKNOWN_KEY_TYPE,
    FORBIDDEN_KEY,
}

/** Extraction outcome for the single declared schema block in one HTML text. */
sealed interface CacStateSchemaExtraction {
    /** Valid block found; [blockJson] is the exact inner JSON text (trimmed). */
    data class Found(
        val schema: CacStateSchema,
        val blockJson: String,
    ) : CacStateSchemaExtraction

    /** No schema block present. */
    data object Absent : CacStateSchemaExtraction

    /** A schema block (or blocks) present but rejected. */
    data class Invalid(
        val reason: CacStateSchemaFailure,
        val key: String? = null,
        val detail: String = "",
    ) : CacStateSchemaExtraction
}

/**
 * Pure extractor for the one declared schema block (ENC-1096):
 * `<script type="application/json" data-cac-state-schema>{...}</script>`.
 * Exactly one block, valid JSON object, known key types only, no
 * `__proto__` keys. Defaults must match their declared type when present.
 */
object CacStateSchemaExtractor {
    private const val FORBIDDEN_KEY: String = "__proto__"
    private const val MIN_VERSION: Int = 0

    private val blockRegex =
        Regex(
            "<script\\b[^>]*\\bdata-cac-state-schema\\b[^>]*>([\\s\\S]*?)</script\\s*>",
            RegexOption.IGNORE_CASE,
        )
    private val json = Json { ignoreUnknownKeys = false }

    private val rootKeys = setOf("version", "keys")
    private val keySpecKeys = setOf("type", "default")

    fun extract(html: String): CacStateSchemaExtraction {
        val blocks = blockRegex.findAll(html).map { it.groupValues[1] }.toList()
        if (blocks.isEmpty()) return CacStateSchemaExtraction.Absent
        if (blocks.size > 1) return CacStateSchemaExtraction.Invalid(CacStateSchemaFailure.MULTIPLE_BLOCKS)
        val blockJson = blocks.single().trim()
        val root = runCatching { json.parseToJsonElement(blockJson) as? JsonObject }.getOrNull()
            ?: return CacStateSchemaExtraction.Invalid(CacStateSchemaFailure.MALFORMED_JSON)
        return parseSchema(root, blockJson)
    }

    private fun parseSchema(
        root: JsonObject,
        blockJson: String,
    ): CacStateSchemaExtraction {
        if (!rootKeys.containsAll(root.keys) || "version" !in root || "keys" !in root) {
            return invalid(CacStateSchemaFailure.INVALID_SHAPE)
        }
        val version = intValue(root["version"])
        val keysElement = root["keys"] as? JsonObject
        if (version == null || version < MIN_VERSION || keysElement == null) {
            return invalid(CacStateSchemaFailure.INVALID_SHAPE)
        }
        val keys = parseKeys(keysElement)
        return when (keys) {
            is KeyParse.Failed -> CacStateSchemaExtraction.Invalid(keys.reason, keys.key, keys.detail)
            is KeyParse.Parsed -> CacStateSchemaExtraction.Found(CacStateSchema(version, keys.keys), blockJson)
        }
    }

    private fun parseKeys(element: JsonObject): KeyParse {
        val out = linkedMapOf<String, CacStateKeySchema>()
        for ((name, spec) in element) {
            if (name.isBlank()) return KeyParse.Failed(CacStateSchemaFailure.INVALID_SHAPE)
            if (name == FORBIDDEN_KEY) return KeyParse.Failed(CacStateSchemaFailure.FORBIDDEN_KEY)
            val parsed = parseKeySpec(spec)
            if (parsed == null) return failureFor(name, spec)
            out[name] = parsed
        }
        return KeyParse.Parsed(out)
    }

    private fun parseKeySpec(element: JsonElement): CacStateKeySchema? {
        val spec = element as? JsonObject ?: return null
        val typeName = (spec["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val type = typeName?.let { keyTypeNamed(it) }
        val hasDefault = "default" in spec
        val defaultValue = spec["default"]
        if (!keySpecKeys.containsAll(spec.keys) || type == null) return null
        if (hasDefault && !typeMatches(type, defaultValue)) return null
        return CacStateKeySchema(type = type, defaultValue = defaultValue, hasDefault = hasDefault)
    }

    private fun failureFor(
        keyName: String,
        spec: JsonElement,
    ): KeyParse.Failed {
        val specObject = spec as? JsonObject
        if (specObject == null || "type" !in specObject) {
            return KeyParse.Failed(CacStateSchemaFailure.INVALID_SHAPE, keyName, "type is missing or spec is not an object")
        }
        val typeElement = specObject["type"]
        val typeName = (typeElement as? JsonPrimitive)?.takeIf { it.isString }?.content
        return when {
            typeName == null ->
                KeyParse.Failed(CacStateSchemaFailure.INVALID_SHAPE, keyName, "type must be a string")
            keyTypeNamed(typeName) != null ->
                KeyParse.Failed(CacStateSchemaFailure.INVALID_SHAPE, keyName, "spec for type=$typeName is invalid")
            else ->
                KeyParse.Failed(CacStateSchemaFailure.UNKNOWN_KEY_TYPE, keyName, "type=$typeName")
        }
    }

    private fun keyTypeNamed(name: String): CacStateKeyType? =
        when (name) {
            "string" -> CacStateKeyType.STRING
            "number" -> CacStateKeyType.NUMBER
            "boolean" -> CacStateKeyType.BOOLEAN
            "array" -> CacStateKeyType.ARRAY
            "object" -> CacStateKeyType.OBJECT
            else -> null
        }

    private fun invalid(reason: CacStateSchemaFailure): CacStateSchemaExtraction.Invalid =
        CacStateSchemaExtraction.Invalid(reason)

    private sealed interface KeyParse {
        data class Parsed(
            val keys: Map<String, CacStateKeySchema>,
        ) : KeyParse

        data class Failed(
            val reason: CacStateSchemaFailure,
            val key: String? = null,
            val detail: String = "",
        ) : KeyParse
    }
}

/** JSON kind of one element under [CacStateKeyType] names; null for JSON null. */
fun jsonKeyTypeOf(element: JsonElement): CacStateKeyType? =
    when (element) {
        is JsonArray -> CacStateKeyType.ARRAY
        is JsonObject -> CacStateKeyType.OBJECT
        is JsonNull -> null
        is JsonPrimitive ->
            when {
                element.isString -> CacStateKeyType.STRING
                element.content == "true" || element.content == "false" -> CacStateKeyType.BOOLEAN
                else -> CacStateKeyType.NUMBER
            }
    }

/** True when [element] has the declared JSON kind (JSON null matches nothing). */
fun typeMatches(
    type: CacStateKeyType,
    element: JsonElement?,
): Boolean = element != null && jsonKeyTypeOf(element) == type

private fun intValue(element: JsonElement?): Int? {
    val primitive = element as? JsonPrimitive ?: return null
    if (primitive.isString) return null
    return primitive.content.toIntOrNull()
}
