package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.application.port.repository.ProvidedModelRoutingPort
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy
import com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import javax.inject.Inject

/**
 * DataStore-backed [ProvidedModelRoutingPort] over the shared settings
 * store (ENC-1077). One JSON string key holds the whole map; reads during
 * [snapshot] collection keep the synchronous value current for the
 * inference request path. No Room involvement (schema lock).
 */
class DataStoreProvidedModelRoutingRepository
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        @ApplicationScope externalScope: CoroutineScope,
    ) : ProvidedModelRoutingPort {
        private val snapshotFlow = MutableStateFlow<Map<String, OpenRouterRoutingConfiguration>>(emptyMap())

        override val snapshot: StateFlow<Map<String, OpenRouterRoutingConfiguration>> =
            snapshotFlow.asStateFlow()

        init {
            dataStore.data
                .map(::decode)
                .distinctUntilChanged()
                .onEach { snapshotFlow.value = it }
                .launchIn(externalScope)
        }

        override suspend fun setForModel(
            modelId: String,
            configuration: OpenRouterRoutingConfiguration,
        ) {
            val normalizedId = modelId.trim()
            if (normalizedId.isEmpty()) return
            var updated: Map<String, OpenRouterRoutingConfiguration> = emptyMap()
            dataStore.edit { prefs ->
                updated = decode(prefs) + (normalizedId to configuration)
                prefs[ROUTING_KEY] = encode(updated)
            }
            snapshotFlow.value = updated
        }

        override suspend fun clear() {
            dataStore.edit { prefs -> prefs.remove(ROUTING_KEY) }
            snapshotFlow.value = emptyMap()
        }

        private fun decode(prefs: Preferences): Map<String, OpenRouterRoutingConfiguration> =
            decode(prefs[ROUTING_KEY])

        private companion object {
            val ROUTING_KEY = stringPreferencesKey("provided_model_routing_json")

            fun decode(raw: String?): Map<String, OpenRouterRoutingConfiguration> {
                if (raw.isNullOrBlank()) return emptyMap()
                val root =
                    try {
                        Json.parseToJsonElement(raw) as? JsonObject
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                if (root == null) return emptyMap()
                return root.entries.mapNotNull { (modelId, element) ->
                    val obj = element as? JsonObject ?: return@mapNotNull null
                    modelId to decodeConfiguration(obj)
                }.toMap()
            }

            fun decodeConfiguration(obj: JsonObject): OpenRouterRoutingConfiguration =
                OpenRouterRoutingConfiguration(
                    providerSort =
                        OpenRouterProviderSort.fromWireValue(
                            (obj["sort"] as? JsonPrimitive)?.contentOrNull,
                        ),
                    allowFallbacks = (obj["allowFallbacks"] as? JsonPrimitive)?.booleanOrNull ?: true,
                    requireParameters =
                        (obj["requireParameters"] as? JsonPrimitive)?.booleanOrNull ?: false,
                    dataCollectionPolicy =
                        OpenRouterDataCollectionPolicy.fromWireValue(
                            (obj["dataCollection"] as? JsonPrimitive)?.contentOrNull,
                        ),
                    zeroDataRetention =
                        (obj["zdr"] as? JsonPrimitive)?.booleanOrNull ?: false,
                    preferredProvider =
                        (obj["preferredProvider"] as? JsonPrimitive)
                            ?.contentOrNull
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() },
                )

            fun encode(configurations: Map<String, OpenRouterRoutingConfiguration>): String =
                buildJsonObject {
                    configurations.forEach { (modelId, config) ->
                        put(
                            modelId,
                            buildJsonObject {
                                put("sort", config.providerSort.wireValue)
                                put("allowFallbacks", config.allowFallbacks)
                                put("requireParameters", config.requireParameters)
                                put("dataCollection", config.dataCollectionPolicy.wireValue)
                                put("zdr", config.zeroDataRetention)
                                config.preferredProvider?.let { put("preferredProvider", it) }
                            },
                        )
                    }
                }.toString()
        }
    }
