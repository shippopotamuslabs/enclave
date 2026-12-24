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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject

/**
 * DataStore-backed [ProvidedModelRoutingPort] over the shared settings
 * store (ENC-1077). One JSON string key holds the whole map; reads during
 * [snapshot] collection keep the synchronous value current for the
 * inference request path. No Room involvement (schema lock).
 *
 * The init DataStore collector is the only writer of [snapshotFlow]:
 * [setForModel] and [clear] only commit the DataStore edit, so a newer
 * save can never be overwritten by a stale collector emission.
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
            dataStore.edit { prefs ->
                val updated = decode(prefs) + (normalizedId to configuration)
                prefs[ROUTING_KEY] = encode(updated)
            }
        }

        override suspend fun clear() {
            dataStore.edit { prefs -> prefs.remove(ROUTING_KEY) }
        }

        private fun decode(prefs: Preferences): Map<String, OpenRouterRoutingConfiguration> =
            decode(prefs[ROUTING_KEY])

        private companion object {
            val ROUTING_KEY = stringPreferencesKey("provided_model_routing_json")

            // encodeDefaults keeps every stored key present; explicitNulls=false
            // omits a null preferredProvider, matching the legacy hand encoding.
            val json =
                Json {
                    encodeDefaults = true
                    explicitNulls = false
                }

            fun decode(raw: String?): Map<String, OpenRouterRoutingConfiguration> {
                if (raw.isNullOrBlank()) return emptyMap()
                val decoded =
                    try {
                        json.decodeFromString<Map<String, ProvidedRoutingConfigurationJson>>(raw)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        return emptyMap()
                    }
                return decoded.mapValues { (_, dto) -> dto.toDomain() }
            }

            fun encode(configurations: Map<String, OpenRouterRoutingConfiguration>): String =
                json.encodeToString(
                    configurations.mapValues { (_, config) -> ProvidedRoutingConfigurationJson.fromDomain(config) },
                )
        }
    }

/**
 * Stored form of one [OpenRouterRoutingConfiguration] (ENC-1077). The
 * [SerialName]s are the keys the legacy hand-written codec stored, so
 * existing installs decode unchanged.
 */
@Serializable
private data class ProvidedRoutingConfigurationJson(
    @SerialName("sort") val sort: String = ROUTING_DEFAULT.sort,
    @SerialName("allowFallbacks") val allowFallbacks: Boolean = ROUTING_DEFAULT.allowFallbacks,
    @SerialName("requireParameters") val requireParameters: Boolean = ROUTING_DEFAULT.requireParameters,
    @SerialName("dataCollection") val dataCollection: String = ROUTING_DEFAULT.dataCollection,
    @SerialName("zdr") val zdr: Boolean = ROUTING_DEFAULT.zdr,
    @SerialName("preferredProvider") val preferredProvider: String? = ROUTING_DEFAULT.preferredProvider,
) {
    fun toDomain(): OpenRouterRoutingConfiguration =
        OpenRouterRoutingConfiguration(
            providerSort = OpenRouterProviderSort.fromWireValue(sort),
            allowFallbacks = allowFallbacks,
            requireParameters = requireParameters,
            dataCollectionPolicy = OpenRouterDataCollectionPolicy.fromWireValue(dataCollection),
            zeroDataRetention = zdr,
            preferredProvider =
                preferredProvider
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() },
        )

    companion object {
        fun fromDomain(config: OpenRouterRoutingConfiguration): ProvidedRoutingConfigurationJson =
            ProvidedRoutingConfigurationJson(
                sort = config.providerSort.wireValue,
                allowFallbacks = config.allowFallbacks,
                requireParameters = config.requireParameters,
                dataCollection = config.dataCollectionPolicy.wireValue,
                zdr = config.zeroDataRetention,
                preferredProvider = config.preferredProvider,
            )
    }
}

// One default domain instance is the single source for every DTO default.
private val ROUTING_DEFAULT_CONFIG = OpenRouterRoutingConfiguration()

private val ROUTING_DEFAULT =
    ProvidedRoutingConfigurationJson(
        sort = ROUTING_DEFAULT_CONFIG.providerSort.wireValue,
        allowFallbacks = ROUTING_DEFAULT_CONFIG.allowFallbacks,
        requireParameters = ROUTING_DEFAULT_CONFIG.requireParameters,
        dataCollection = ROUTING_DEFAULT_CONFIG.dataCollectionPolicy.wireValue,
        zdr = ROUTING_DEFAULT_CONFIG.zeroDataRetention,
        preferredProvider = ROUTING_DEFAULT_CONFIG.preferredProvider,
    )
