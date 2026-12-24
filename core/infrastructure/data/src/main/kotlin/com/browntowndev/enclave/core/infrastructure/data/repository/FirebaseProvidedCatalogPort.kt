package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import com.browntowndev.enclave.application.port.repository.ProvidedCatalogPort
import com.browntowndev.enclave.application.usecase.provided.ProvidedRosterData
import com.browntowndev.enclave.core.infrastructure.data.R
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.xmlpull.v1.XmlPullParser
import javax.inject.Inject
import javax.inject.Singleton

/** Remote Config parameter name shared with the server roster source (ENC-1042). */
internal const val PROVIDED_MODELS_RC_PARAM = "provided_models_json"

/**
 * Firebase Remote Config-backed [ProvidedCatalogPort] (ENC-1042).
 *
 * The bundled `remote_config_defaults.xml` in this module is the only
 * shipped roster copy and doubles as the Remote Config SDK defaults:
 * until the first successful fetch-and-activate, the flows serve the
 * parsed bundled defaults. A parse or fetch failure keeps the prior
 * values and never crashes the caller.
 */
@Singleton
class FirebaseProvidedCatalogPort
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : ProvidedCatalogPort {
        private val remoteConfig: FirebaseRemoteConfig = FirebaseRemoteConfig.getInstance()

        override val roster = MutableStateFlow<List<ProvidedRosterModel>>(emptyList())
        override val defaultEnabledModelIds = MutableStateFlow<Set<String>>(emptySet())

        init {
            try {
                remoteConfig.setDefaultsAsync(R.xml.remote_config_defaults)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Defaults registration is best-effort; the direct XML
                // parse below still seeds the initial snapshot.
                Unit
            }
            parseBundledDefaults(context)?.let { applyParsed(it) }
        }

        override suspend fun refresh() {
            try {
                remoteConfig.fetchAndActivate().await()
                parseProvidedModelsJson(remoteConfig.getString(PROVIDED_MODELS_RC_PARAM))
                    ?.let { applyParsed(it) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Keep prior values on any fetch/parse failure.
                Unit
            }
        }

        private fun applyParsed(parsed: ProvidedRosterData) {
            roster.value = parsed.roster
            defaultEnabledModelIds.value = parsed.defaultEnabledModelIds
        }

        private fun parseBundledDefaults(context: Context): ProvidedRosterData? =
            try {
                val parser = context.resources.getXml(R.xml.remote_config_defaults)
                var event = parser.eventType
                var foundKey = false
                val jsonText = StringBuilder()
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.name == "entry") {
                        foundKey =
                            parser.getAttributeValue(null, "key") == PROVIDED_MODELS_RC_PARAM
                    } else if (event == XmlPullParser.TEXT && foundKey) {
                        // A long JSON value can arrive in several TEXT chunks.
                        jsonText.append(parser.text)
                    }
                    event = parser.next()
                }
                jsonText.toString().trim().takeIf { it.isNotEmpty() }?.let(::parseProvidedModelsJson)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
    }

/**
 * Parses a `provided_models_json` value defensively (ENC-1042).
 *
 * Any malformed entry (wrong types, non-finite or negative numbers)
 * makes the whole payload unusable and returns null, matching the
 * server parser in `providedRoster.ts`.
 */
internal fun parseProvidedModelsJson(raw: String?): ProvidedRosterData? {
    if (raw.isNullOrBlank()) {
        return null
    }
    val root = parseRootObject(raw) ?: return null
    val rosterArray = root.field("roster") { it.jsonArray } ?: return null
    val defaultsArray = root.field("defaultEnabledIds") { it.jsonArray } ?: return null
    val entries = rosterArray.map { parseRosterEntry(it) }
    val defaults = parseDefaultIds(defaultsArray)
    val models = entries.filterIsInstance<RosterEntryParse.Valid>().map { it.model }
    return if (entries.any { it is RosterEntryParse.Malformed } || defaults == null) {
        null
    } else {
        ProvidedRosterData(roster = models, defaultEnabledModelIds = defaults)
    }
}

private fun parseRootObject(raw: String): kotlinx.serialization.json.JsonObject? =
    try {
        Json.parseToJsonElement(raw).jsonObjectOrNull()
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

    data object Disabled : RosterEntryParse

    data object Malformed : RosterEntryParse
}

private fun parseRosterEntry(entry: JsonElement): RosterEntryParse {
    val obj = entry.jsonObjectOrNull() ?: return RosterEntryParse.Malformed
    return when (obj.field("enabled") { it.jsonPrimitive.booleanOrNull }) {
        null -> RosterEntryParse.Malformed
        false -> RosterEntryParse.Disabled
        true -> buildRosterModel(obj)?.let(RosterEntryParse::Valid) ?: RosterEntryParse.Malformed
    }
}

private fun buildRosterModel(obj: kotlinx.serialization.json.JsonObject): ProvidedRosterModel? {
    val capabilities = obj.field("capabilities") { it.jsonObject }
    val pricing = obj.field("pricing") { it.jsonObject }
    // upstreamId is validated for shape parity with the server roster;
    // the client never rewrites upstream ids, so it is not kept.
    val fields =
        RosterFields(
            modelId = obj.stringField("modelId"),
            upstreamId = obj.stringField("upstreamId"),
            displayName = obj.stringField("displayName"),
            vision = capabilities?.field("vision") { it.jsonPrimitive.booleanOrNull },
            reasoning = capabilities?.field("reasoning") { it.jsonPrimitive.booleanOrNull },
            contextLength = obj.field("contextLength") { it.jsonPrimitive.intOrNull },
            prompt = pricing?.field("promptUsdPerMillion") { it.jsonPrimitive.doubleOrNull },
            completion = pricing?.field("completionUsdPerMillion") { it.jsonPrimitive.doubleOrNull },
        )
    return fields.toModel()
}

private data class RosterFields(
    val modelId: String?,
    val upstreamId: String?,
    val displayName: String?,
    val vision: Boolean?,
    val reasoning: Boolean?,
    val contextLength: Int?,
    val prompt: Double?,
    val completion: Double?,
) {
    fun toModel(): ProvidedRosterModel? {
        val validContext = contextLength?.takeIf { it >= 0 }
        val validPrompt = prompt?.takeIf { isValidNumber(it) }
        val validCompletion = completion?.takeIf { isValidNumber(it) }
        return when {
            modelId == null || displayName == null || upstreamId == null -> null
            vision == null || reasoning == null -> null
            validContext == null || validPrompt == null || validCompletion == null -> null
            else ->
                ProvidedRosterModel(
                    modelId = modelId,
                    displayName = displayName,
                    isMultimodal = vision,
                    contextLength = validContext,
                    promptUsdPerMillion = validPrompt,
                    completionUsdPerMillion = validCompletion,
                    supportsReasoning = reasoning,
                )
        }
    }
}

private fun isValidNumber(value: Double): Boolean = value >= 0 && value.isFinite()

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

private fun kotlinx.serialization.json.JsonObject.stringField(name: String): String? =
    this[name]?.stringContentOrNull()?.takeIf { it.isNotEmpty() }
