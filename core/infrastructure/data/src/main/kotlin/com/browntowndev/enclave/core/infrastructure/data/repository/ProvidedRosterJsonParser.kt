package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.config.ProvidedRosterSnapshot
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.xmlpull.v1.XmlPullParser

/**
 * Parses a `provided_models_json` value defensively (ENC-1042).
 *
 * Validation parity with the server parser in `providedRoster.ts`:
 * every roster row is validated fully (all fields, including
 * `tools` and `maxOutputTokens`) before the `enabled` filter runs,
 * so a malformed disabled row makes the whole payload unusable on
 * both sides. `contextLength` and `maxOutputTokens` must be
 * non-negative integers; pricing values must be finite and
 * non-negative. An empty roster array, a roster with no enabled
 * entry, and a roster with duplicate `modelId` values are unusable;
 * an empty `defaultEnabledIds` array is valid. Disabled rows are dropped
 * here (the server keeps them with their `enabled` flag); validated
 * `tools`, `maxOutputTokens`, and `upstreamId` values are not stored
 * because the domain row does not carry them.
 */
internal fun parseProvidedModelsJson(raw: String?): ProvidedRosterSnapshot? {
    if (raw.isNullOrBlank()) {
        return null
    }
    val root =
        try {
            Json.parseToJsonElement(raw).jsonObjectOrNull()
        } catch (_: Exception) {
            null
        } ?: return null
    val rosterArray = root.field("roster") { it.jsonArray }?.takeIf { it.isNotEmpty() } ?: return null
    val defaultsArray = root.field("defaultEnabledIds") { it.jsonArray } ?: return null
    val entries = rosterArray.map { parseRosterEntry(it) }
    val defaults = parseDefaultIds(defaultsArray)
    val models = entries.filterIsInstance<RosterEntryParse.Valid>().map { it.model }
    val allModelIds =
        entries.mapNotNull { entry ->
            when (entry) {
                is RosterEntryParse.Valid -> entry.model.modelId
                is RosterEntryParse.Disabled -> entry.modelId
                is RosterEntryParse.Malformed -> null
            }
        }
    val payloadUnusable =
        entries.any { it is RosterEntryParse.Malformed } || defaults == null
    val rosterUnusable = allModelIds.size != allModelIds.toSet().size || models.isEmpty()
    return if (payloadUnusable || rosterUnusable) {
        null
    } else {
        ProvidedRosterSnapshot(roster = models, defaultEnabledModelIds = defaults)
    }
}

/**
 * Parses the bundled `remote_config_defaults.xml` entry for
 * [PROVIDED_MODELS_RC_PARAM] (ENC-1042). A long JSON value can
 * arrive in several TEXT chunks, so text accumulates until the
 * entry ends.
 */
internal fun parseBundledDefaultsXml(parser: XmlPullParser): ProvidedRosterSnapshot? =
    try {
        var event = parser.eventType
        var foundKey = false
        val jsonText = StringBuilder()
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "entry") {
                foundKey =
                    parser.getAttributeValue(null, "key") == PROVIDED_MODELS_RC_PARAM
            } else if (event == XmlPullParser.TEXT && foundKey) {
                jsonText.append(parser.text)
            }
            event = parser.next()
        }
        jsonText.toString().trim().takeIf { it.isNotEmpty() }?.let(::parseProvidedModelsJson)
    } catch (_: Exception) {
        null
    }

private fun parseDefaultIds(entries: List<JsonElement>): Set<String>? {
    val ids = linkedSetOf<String>()
    for (entry in entries) {
        val id = entry.stringContentOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        ids += id
    }
    return ids
}

private sealed interface RosterEntryParse {
    data class Valid(
        val model: ProvidedRosterModel,
    ) : RosterEntryParse

    data class Disabled(
        val modelId: String,
    ) : RosterEntryParse

    data object Malformed : RosterEntryParse
}

private fun parseRosterEntry(entry: JsonElement): RosterEntryParse {
    val obj = entry.jsonObjectOrNull() ?: return RosterEntryParse.Malformed
    val enabled = obj.field("enabled") { it.jsonPrimitive.nonString()?.booleanOrNull }
    val model = buildRosterModel(obj) ?: return RosterEntryParse.Malformed
    return if (enabled == true) {
        RosterEntryParse.Valid(model)
    } else if (enabled == false) {
        RosterEntryParse.Disabled(model.modelId)
    } else {
        RosterEntryParse.Malformed
    }
}

private fun buildRosterModel(obj: kotlinx.serialization.json.JsonObject): ProvidedRosterModel? {
    val capabilities = obj.field("capabilities") { it.jsonObject }
    val pricing = obj.field("pricing") { it.jsonObject }
    // upstreamId, tools, and maxOutputTokens are validated for shape
    // parity with the server roster; the client never rewrites
    // upstream ids and does not store tools/maxOutputTokens, so
    // those validated values are not kept.
    val fields =
        RosterFields(
            modelId = obj.field("modelId") { it.stringContentOrNull()?.takeIf { s -> s.isNotEmpty() } },
            upstreamId = obj.field("upstreamId") { it.stringContentOrNull()?.takeIf { s -> s.isNotEmpty() } },
            displayName = obj.field("displayName") { it.stringContentOrNull()?.takeIf { s -> s.isNotEmpty() } },
            vision = capabilities?.field("vision") { it.jsonPrimitive.nonString()?.booleanOrNull },
            reasoning = capabilities?.field("reasoning") { it.jsonPrimitive.nonString()?.booleanOrNull },
            tools = capabilities?.field("tools") { it.jsonPrimitive.nonString()?.booleanOrNull },
            contextLength = obj.field("contextLength") { it.jsonPrimitive.nonNegativeIntOrNull() },
            maxOutputTokens = obj.field("maxOutputTokens") { it.jsonPrimitive.nonNegativeIntOrNull() },
            prompt = pricing?.field("promptUsdPerMillion") { it.jsonPrimitive.nonString()?.doubleOrNull },
            completion =
                pricing?.field("completionUsdPerMillion") { it.jsonPrimitive.nonString()?.doubleOrNull },
            // ENC-1306: optional like the server roster parser; a
            // non-boolean value reads as false and never malforms.
            requiresDataCollection =
                obj.field("requiresDataCollection") { it.jsonPrimitive.nonString()?.booleanOrNull } ?: false,
        )
    return fields.toModel()
}

/**
 * Validated roster fields. `upstreamId`, `tools`, and
 * `maxOutputTokens` are validated for server parity (ENC-1042) and
 * intentionally not stored in the domain row.
 */
private data class RosterFields(
    val modelId: String?,
    val upstreamId: String?,
    val displayName: String?,
    val vision: Boolean?,
    val reasoning: Boolean?,
    val tools: Boolean?,
    val contextLength: Int?,
    val maxOutputTokens: Int?,
    val prompt: Double?,
    val completion: Double?,
    val requiresDataCollection: Boolean = false,
) {
    fun toModel(): ProvidedRosterModel? {
        val validPrompt = prompt?.takeIf { it >= 0 && it.isFinite() }
        val validCompletion = completion?.takeIf { it >= 0 && it.isFinite() }
        return when {
            modelId == null || displayName == null || upstreamId == null -> null
            vision == null || reasoning == null || tools == null -> null
            contextLength == null || maxOutputTokens == null -> null
            validPrompt == null || validCompletion == null -> null
            else ->
                ProvidedRosterModel(
                    modelId = modelId,
                    displayName = displayName,
                    isMultimodal = vision,
                    contextLength = contextLength,
                    promptUsdPerMillion = validPrompt,
                    completionUsdPerMillion = validCompletion,
                    supportsReasoning = reasoning,
                    requiresDataCollection = requiresDataCollection,
                )
        }
    }
}

/**
 * Non-string scalars only (ENC-1042 parity): JSON strings such as
 * `"enabled":"true"` or `"promptUsdPerMillion":"1.25"` must reject,
 * matching the server's `typeof` checks.
 */
private fun kotlinx.serialization.json.JsonPrimitive.nonString():
    kotlinx.serialization.json.JsonPrimitive? = if (isString) null else this

/**
 * Non-negative integers only (ENC-1042 parity rule): fractional
 * values such as `1.5` are rejected on both sides. Integer-valued
 * numbers (`400000`, `400000.0`) parse to the same [Int].
 */
private fun kotlinx.serialization.json.JsonPrimitive.nonNegativeIntOrNull(): Int? {
    if (isString) {
        return null
    }
    val value = doubleOrNull ?: return null
    if (!value.isFinite() || value < 0) {
        return null
    }
    if (value % 1.0 != 0.0 || value > Int.MAX_VALUE) {
        return null
    }
    return value.toInt()
}

private fun JsonElement.jsonObjectOrNull(): kotlinx.serialization.json.JsonObject? =
    try {
        jsonObject
    } catch (_: Exception) {
        null
    }

private fun JsonElement.stringContentOrNull(): String? =
    try {
        jsonPrimitive.takeIf { it.isString }?.content
    } catch (_: Exception) {
        null
    }

private fun <T> kotlinx.serialization.json.JsonObject.field(
    name: String,
    extract: (JsonElement) -> T?,
): T? =
    try {
        this[name]?.let(extract)
    } catch (_: Exception) {
        null
    }

