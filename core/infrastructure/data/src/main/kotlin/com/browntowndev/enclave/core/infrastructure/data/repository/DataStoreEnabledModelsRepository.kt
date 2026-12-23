package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * DataStore-backed [EnabledModelsPort] over the shared settings store (ENC-664).
 * No Room involvement (schema lock).
 */
class DataStoreEnabledModelsRepository
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) : EnabledModelsPort {
        override fun observeState(): Flow<EnabledModelsState> = dataStore.data.map(::decode)

        override suspend fun getState(): EnabledModelsState = observeState().first()

        override suspend fun setModelEnabled(
            modelId: String,
            enabled: Boolean,
        ) {
            dataStore.edit { prefs ->
                val updated = decode(prefs).withModelEnabled(modelId, enabled)
                prefs[ENABLED_MODEL_IDS_KEY] = updated.enabledModelIds
                prefs[ENABLED_MODELS_SEEDED_KEY] = updated.isSeeded
            }
        }

        override suspend fun seedIfUnseeded(starterModelIds: Set<String>): Boolean {
            var seeded = false
            dataStore.edit { prefs ->
                val (updated, didSeed) = decode(prefs).seededWith(starterModelIds)
                seeded = didSeed
                if (didSeed) {
                    prefs[ENABLED_MODEL_IDS_KEY] = updated.enabledModelIds
                    prefs[ENABLED_MODELS_SEEDED_KEY] = updated.isSeeded
                }
            }
            return seeded
        }

        override suspend fun clear() {
            dataStore.edit { prefs ->
                prefs.remove(ENABLED_MODEL_IDS_KEY)
                prefs.remove(ENABLED_MODELS_SEEDED_KEY)
            }
        }

        private fun decode(prefs: Preferences): EnabledModelsState =
            EnabledModelsState.fromRaw(
                rawIds = prefs[ENABLED_MODEL_IDS_KEY].orEmpty(),
                isSeeded = prefs[ENABLED_MODELS_SEEDED_KEY] == true || prefs.contains(ENABLED_MODEL_IDS_KEY),
            )

        private companion object {
            val ENABLED_MODEL_IDS_KEY = stringSetPreferencesKey("enabled_provided_model_ids")
            val ENABLED_MODELS_SEEDED_KEY = booleanPreferencesKey("enabled_provided_models_seeded")
        }
    }
