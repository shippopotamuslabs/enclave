package com.browntowndev.enclave.core.infrastructure.data.cac
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString

internal class CacEnvironmentManagementPortImplDraftDelegate(
    private val dataStore: DataStore<Preferences>,
    private val dashboardHttp: CacDashboardHttp,
) {
    suspend fun fetchDaemonEnvironmentList(): List<DaemonEnvironmentDto> {
        val body = dashboardHttp.get("/api/environments").unwrapOrThrow("environments")
        return decodeCacPayload<List<DaemonEnvironmentDto>>(body)
    }

    suspend fun cacheLocalDraft(draft: CacEnvironmentDraft) {
        dataStore.edit { preferences ->
            preferences[keyFor(draft.name)] = cacMcpJson.encodeToString(LocalEnvironmentDraftDto.from(draft))
        }
    }

    suspend fun clearLocalDraft(name: String) {
        dataStore.edit { preferences -> preferences.remove(keyFor(name)) }
    }

    suspend fun readLocalDraft(name: String): LocalEnvironmentDraftDto? {
        val raw = dataStore.data.first()[keyFor(name)] ?: return null
        return decodeLocalDraft(raw)
    }

    suspend fun readAllLocalDrafts(): List<LocalEnvironmentDraftDto> {
        val entries = dataStore.data.first().asMap()
        return entries.entries
            .filter { (key, value) -> key.name.startsWith(CacEnvironmentManagementPortImpl.KEY_PREFIX) && value is String }
            .mapNotNull { (_, value) -> decodeLocalDraft(value as String) }
    }

    fun decodeLocalDraft(raw: String): LocalEnvironmentDraftDto? =
        try {
            cacMcpJson.decodeFromString<LocalEnvironmentDraftDto>(raw)
        } catch (_: SerializationException) {
            null
        }

    fun keyFor(environmentName: String) = stringPreferencesKey(CacEnvironmentManagementPortImpl.KEY_PREFIX + environmentName)
}
