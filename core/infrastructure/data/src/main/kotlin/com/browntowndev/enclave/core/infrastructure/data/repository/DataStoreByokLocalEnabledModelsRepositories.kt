package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.browntowndev.enclave.application.port.repository.ByokEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.ByokFalMediaEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.LocalEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.ProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * DataStore-backed [ByokEnabledModelsPort] over the shared settings store (ENC-1045).
 * Distinct keys from the Provided allowlist; no Room involvement (schema lock).
 */
class DataStoreByokEnabledModelsRepository
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) : ByokEnabledModelsPort {
        override fun observeState(): Flow<ByokEnabledModelsState> =
            dataStore.data.map(::decode).distinctUntilChanged()

        override suspend fun getState(): ByokEnabledModelsState = observeState().first()

        override suspend fun setModelEnabled(
            configId: String,
            enabled: Boolean,
            unseededBaselineIds: Set<String>,
        ) {
            dataStore.edit { prefs ->
                val updated =
                    decode(prefs).withConfigEnabled(
                        configId = configId,
                        enabled = enabled,
                        unseededBaselineIds = unseededBaselineIds,
                    )
                prefs[ENABLED_CONFIG_IDS_KEY] = updated.enabledConfigIds
                prefs[ENABLED_MODELS_SEEDED_KEY] = updated.isSeeded
            }
        }

        override suspend fun clear() {
            dataStore.edit { prefs ->
                prefs.remove(ENABLED_CONFIG_IDS_KEY)
                prefs.remove(ENABLED_MODELS_SEEDED_KEY)
            }
        }

        private fun decode(prefs: Preferences): ByokEnabledModelsState =
            ByokEnabledModelsState.fromRaw(
                rawIds = prefs[ENABLED_CONFIG_IDS_KEY].orEmpty(),
                isSeeded = prefs[ENABLED_MODELS_SEEDED_KEY] == true,
            )

        private companion object {
            val ENABLED_CONFIG_IDS_KEY = stringSetPreferencesKey("enabled_byok_config_ids")
            val ENABLED_MODELS_SEEDED_KEY = booleanPreferencesKey("enabled_byok_models_seeded")
        }
    }

/**
 * DataStore-backed [LocalEnabledModelsPort] over the shared settings store (ENC-1045).
 * Distinct keys from the Provided and BYOK allowlists; no Room involvement.
 */
class DataStoreLocalEnabledModelsRepository
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) : LocalEnabledModelsPort {
        override fun observeState(): Flow<LocalEnabledModelsState> =
            dataStore.data.map(::decode).distinctUntilChanged()

        override suspend fun getState(): LocalEnabledModelsState = observeState().first()

        override suspend fun setModelEnabled(
            configId: String,
            enabled: Boolean,
            unseededBaselineIds: Set<String>,
        ) {
            dataStore.edit { prefs ->
                val updated =
                    decode(prefs).withConfigEnabled(
                        configId = configId,
                        enabled = enabled,
                        unseededBaselineIds = unseededBaselineIds,
                    )
                prefs[ENABLED_CONFIG_IDS_KEY] = updated.enabledConfigIds
                prefs[ENABLED_MODELS_SEEDED_KEY] = updated.isSeeded
            }
        }

        override suspend fun clear() {
            dataStore.edit { prefs ->
                prefs.remove(ENABLED_CONFIG_IDS_KEY)
                prefs.remove(ENABLED_MODELS_SEEDED_KEY)
            }
        }

        private fun decode(prefs: Preferences): LocalEnabledModelsState =
            LocalEnabledModelsState.fromRaw(
                rawIds = prefs[ENABLED_CONFIG_IDS_KEY].orEmpty(),
                isSeeded = prefs[ENABLED_MODELS_SEEDED_KEY] == true,
            )

        private companion object {
            val ENABLED_CONFIG_IDS_KEY = stringSetPreferencesKey("enabled_local_config_ids")
            val ENABLED_MODELS_SEEDED_KEY = booleanPreferencesKey("enabled_local_models_seeded")
        }
    }

/**
 * DataStore-backed [ProvidedMediaEnabledModelsPort] over the shared settings
 * store (ENC-1158). Distinct keys from the Provided chat, BYOK, and Local
 * allowlists; no Room involvement (schema lock).
 */
class DataStoreProvidedMediaEnabledModelsRepository
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) : ProvidedMediaEnabledModelsPort {
        override fun observeState(): Flow<ProvidedMediaEnabledModelsState> =
            dataStore.data.map(::decode).distinctUntilChanged()

        override suspend fun getState(): ProvidedMediaEnabledModelsState = observeState().first()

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
                prefs[DISABLED_MODEL_IDS_KEY] = updated.disabledModelIds
            }
        }

        override suspend fun setModelDisabledOverride(
            modelId: String,
            disabled: Boolean,
        ) {
            dataStore.edit { prefs ->
                val updated = decode(prefs).withModelDisabledOverride(modelId = modelId, disabled = disabled)
                prefs[ENABLED_MODEL_IDS_KEY] = updated.enabledModelIds
                prefs[ENABLED_MODELS_SEEDED_KEY] = updated.isSeeded
                prefs[DISABLED_MODEL_IDS_KEY] = updated.disabledModelIds
            }
        }

        override suspend fun clear() {
            dataStore.edit { prefs ->
                prefs.remove(ENABLED_MODEL_IDS_KEY)
                prefs.remove(ENABLED_MODELS_SEEDED_KEY)
                prefs.remove(DISABLED_MODEL_IDS_KEY)
            }
        }

        private fun decode(prefs: Preferences): ProvidedMediaEnabledModelsState =
            ProvidedMediaEnabledModelsState.fromRaw(
                rawIds = prefs[ENABLED_MODEL_IDS_KEY].orEmpty(),
                isSeeded = prefs[ENABLED_MODELS_SEEDED_KEY] == true,
                rawDisabledIds = prefs[DISABLED_MODEL_IDS_KEY].orEmpty(),
            )

        private companion object {
            val ENABLED_MODEL_IDS_KEY = stringSetPreferencesKey("enabled_provided_media_model_ids")
            val ENABLED_MODELS_SEEDED_KEY = booleanPreferencesKey("enabled_provided_media_models_seeded")
            val DISABLED_MODEL_IDS_KEY = stringSetPreferencesKey("disabled_provided_media_model_ids")
        }
    }

/**
 * DataStore-backed [ByokFalMediaEnabledModelsPort] (ENC-1315). Distinct keys
 * from the Provided Fal allowlist; no Room involvement (schema lock). State
 * type and seeding rules mirror [DataStoreProvidedMediaEnabledModelsRepository].
 */
class DataStoreByokFalMediaEnabledModelsRepository
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) : ByokFalMediaEnabledModelsPort {
        override fun observeState(): Flow<ProvidedMediaEnabledModelsState> =
            dataStore.data.map(::decode).distinctUntilChanged()

        override suspend fun getState(): ProvidedMediaEnabledModelsState = observeState().first()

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

        override suspend fun clear() {
            dataStore.edit { prefs ->
                prefs.remove(ENABLED_MODEL_IDS_KEY)
                prefs.remove(ENABLED_MODELS_SEEDED_KEY)
            }
        }

        private fun decode(prefs: Preferences): ProvidedMediaEnabledModelsState =
            ProvidedMediaEnabledModelsState.fromRaw(
                rawIds = prefs[ENABLED_MODEL_IDS_KEY].orEmpty(),
                isSeeded = prefs[ENABLED_MODELS_SEEDED_KEY] == true,
            )

        private companion object {
            val ENABLED_MODEL_IDS_KEY = stringSetPreferencesKey("enabled_byok_fal_media_model_keys")
            val ENABLED_MODELS_SEEDED_KEY = booleanPreferencesKey("enabled_byok_fal_media_models_seeded")
        }
    }
