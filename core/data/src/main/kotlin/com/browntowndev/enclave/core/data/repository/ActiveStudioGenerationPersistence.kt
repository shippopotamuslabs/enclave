package com.browntowndev.enclave.core.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.core.data.security.AadContext
import com.browntowndev.enclave.core.data.security.EncryptionLockedException
import com.browntowndev.enclave.core.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.data.security.SensitivePersistenceLockedException
import com.browntowndev.enclave.domain.port.repository.ActiveStudioGeneration
import com.browntowndev.enclave.domain.qualifier.StudioActiveGenerationDataStore
import kotlinx.coroutines.flow.firstOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActiveStudioGenerationPersistence
    @Inject
    constructor(
        @param:StudioActiveGenerationDataStore private val dataStore: DataStore<Preferences>,
        private val localEncryption: LocalDataEncryptionService = LocalDataEncryptionService.NoOp,
    ) {
        private val activeGenerationKey = stringPreferencesKey("studio_active_generation")
        private val payloadAad =
            AadContext("ActiveStudioGeneration", "payload", "studio_active_generation").toBytes()

        suspend fun persist(generation: ActiveStudioGeneration) {
            val encoded = ActiveStudioGenerationCodec.encode(generation)
            dataStore.edit { preferences ->
                preferences[activeGenerationKey] = localEncryption.encryptString(encoded, payloadAad)
            }
        }

        suspend fun clear() {
            dataStore.edit { preferences ->
                preferences.remove(activeGenerationKey)
            }
        }

        suspend fun load(): ActiveStudioGeneration? {
            val raw = dataStore.data.firstOrNull()?.get(activeGenerationKey) ?: return null
            if (!localEncryption.isEncrypted(raw)) {
                if (!localEncryption.isUnlocked()) {
                    throw SensitivePersistenceLockedException("Vault locked")
                }
                val legacy = ActiveStudioGenerationCodec.decode(raw) ?: return null
                persist(legacy)
                return legacy
            }
            val json =
                try {
                    localEncryption.decryptString(raw, payloadAad)
                } catch (locked: EncryptionLockedException) {
                    throw SensitivePersistenceLockedException("Vault locked").also { it.initCause(locked) }
                }
            return ActiveStudioGenerationCodec.decode(json)
        }
    }
