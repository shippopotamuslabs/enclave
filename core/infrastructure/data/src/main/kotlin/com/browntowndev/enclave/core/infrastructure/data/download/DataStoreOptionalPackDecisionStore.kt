package com.browntowndev.enclave.core.infrastructure.data.download

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [OptionalPackDecisionPort] persisted in the shared settings DataStore.
 * No Room involvement (schema lock).
 */
@Singleton
class DataStoreOptionalPackDecisionStore
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) : OptionalPackDecisionPort {
        private companion object {
            const val KEY_PREFIX = "optional_pack_decision_"
        }

        override fun observeDecisions(): Flow<Map<String, OptionalPackDecision>> =
            dataStore.data.map { preferences ->
                buildMap {
                    preferences.asMap().forEach { (key, value) ->
                        if (key.name.startsWith(KEY_PREFIX)) {
                            val packId = key.name.removePrefix(KEY_PREFIX)
                            val decision = OptionalPackDecision.fromStorageValue(value as? String)
                            if (packId.isNotBlank() && decision != OptionalPackDecision.NOT_CHOSEN) {
                                put(packId, decision)
                            }
                        }
                    }
                }
            }

        override suspend fun getDecisions(): Map<String, OptionalPackDecision> = observeDecisions().first()

        override suspend fun getDecision(packId: String): OptionalPackDecision =
            observeDecisions().map { it[packId] ?: OptionalPackDecision.NOT_CHOSEN }.first()

        override suspend fun setDecision(
            packId: String,
            decision: OptionalPackDecision,
        ) {
            setDecisions(mapOf(packId to decision))
        }

        override suspend fun setDecisions(decisions: Map<String, OptionalPackDecision>) {
            require(decisions.keys.all { it.isNotBlank() }) { "packId must not be blank" }
            if (decisions.isEmpty()) {
                return
            }
            dataStore.edit { preferences ->
                decisions.forEach { (packId, decision) ->
                    val key = stringPreferencesKey("$KEY_PREFIX$packId")
                    if (decision == OptionalPackDecision.NOT_CHOSEN) {
                        preferences.remove(key)
                    } else {
                        preferences[key] = decision.storageValue
                    }
                }
            }
        }
    }
