package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptionLockedException
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceLockedException
import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import com.browntowndev.enclave.application.qualifier.StudioActiveGenerationDataStore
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
            val stored = encryptPayload(encoded)
            dataStore.edit { preferences ->
                preferences[activeGenerationKey] = stored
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
            val json = decryptStoredPayload(raw) ?: return null
            return ActiveStudioGenerationCodec.decode(json)
        }

        private fun encryptPayload(plaintext: String): String =
            try {
                localEncryption.encryptString(plaintext, payloadAad)
            } catch (locked: EncryptionLockedException) {
                throwVaultLocked(locked)
            }

        private fun decryptStoredPayload(raw: String): String? =
            try {
                localEncryption.decryptString(raw, payloadAad)
            } catch (locked: EncryptionLockedException) {
                throwVaultLocked(locked)
            } catch (_: Exception) {
                null
            }

        private fun throwVaultLocked(cause: Exception): Nothing =
            throw SensitivePersistenceLockedException("Vault locked").also { it.initCause(cause) }
    }
