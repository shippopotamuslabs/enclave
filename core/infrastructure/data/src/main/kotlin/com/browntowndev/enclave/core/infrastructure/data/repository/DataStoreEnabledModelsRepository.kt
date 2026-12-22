package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.domain.model.config.EnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.SeedEnabledModelsOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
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
        override fun observeState(): Flow<EnabledModelsState> =
            dataStore.data.map(::decode).distinctUntilChanged()

        override suspend fun getState(): EnabledModelsState = observeState().first()

        override suspend fun setModelEnabled(
            modelId: String,
            enabled: Boolean,
            unseededBaselineIds: Set<String>,
        ) {
            dataStore.edit { prefs ->
                val updated =
                    decode(prefs).withModelEnabled(
                        modelId = modelId,
                        enabled = enabled,
                        unseededBaselineIds = unseededBaselineIds,
                    )
                prefs[ENABLED_MODEL_IDS_KEY] = updated.enabledModelIds
                prefs[ENABLED_MODELS_SEEDED_KEY] = updated.isSeeded
            }
        }

        override suspend fun seedIfUnseeded(starterModelIds: Set<String>): SeedEnabledModelsOutcome {
            val current = getState()
            if (current.isSeeded) return SeedEnabledModelsOutcome.AlreadySeeded
            val sanitized = EnabledModelsPolicy.normalizeIds(starterModelIds)
            if (sanitized.isEmpty()) return SeedEnabledModelsOutcome.EmptyStarterIds
            // `updateData` re-runs the single domain transition against the
            // authoritative prefs under the DataStore lock, so a concurrent
            // seed still wins exactly once; the returned prefs then show
            // whether this call's ids landed.
            val after =
                decode(
                    dataStore.updateData { prefs ->
                        val (updated, outcome) = decode(prefs).seededWith(starterModelIds)
                        if (outcome == SeedEnabledModelsOutcome.Seeded) {
                            prefs.toMutablePreferences().apply {
                                this[ENABLED_MODEL_IDS_KEY] = updated.enabledModelIds
                                this[ENABLED_MODELS_SEEDED_KEY] = updated.isSeeded
                            }
                        } else {
                            prefs
                        }
                    },
                )
            return if (after.isSeeded && after.enabledModelIds == sanitized) {
                SeedEnabledModelsOutcome.Seeded
            } else {
                SeedEnabledModelsOutcome.AlreadySeeded
            }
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
                isSeeded = prefs[ENABLED_MODELS_SEEDED_KEY] == true,
            )

        private companion object {
            val ENABLED_MODEL_IDS_KEY = stringSetPreferencesKey("enabled_provided_model_ids")
            val ENABLED_MODELS_SEEDED_KEY = booleanPreferencesKey("enabled_provided_models_seeded")
        }
    }
