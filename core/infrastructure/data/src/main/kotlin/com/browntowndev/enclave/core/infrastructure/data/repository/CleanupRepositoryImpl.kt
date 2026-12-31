package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.application.port.repository.CleanupPort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncStateStore
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.sync.LIBRARY_FILES_DIR
import com.browntowndev.enclave.core.infrastructure.data.sync.LIBRARY_PREVIEWS_DIR
import com.browntowndev.enclave.core.infrastructure.data.sync.SearchToolSettingsSyncQueue
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

class CleanupRepositoryImpl
    // ENC-943: Hilt DI constructor; grouping would hide the injected graph.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: EnclaveDatabase,
        private val apiKeyManager: ApiKeyManager,
        private val syncTrigger: CloudSyncTrigger,
        private val preferencesDataStore: DataStore<Preferences>,
        private val searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue,
        private val studioRepository: StudioPort,
        private val embeddingRegenerationCoordinator: EmbeddingRegenerationCoordinator,
        // Optional only for unit tests; production wiring supplies it.
        private val cacCredentialPort: CacCredentialPort? = null,
    ) : CleanupPort {
        override suspend fun clearAllData() {
            syncTrigger.cancelAllSyncWork()
            embeddingRegenerationCoordinator.clearPending()
            database.cleanupDao().clearUserData()
            withContext(Dispatchers.IO) {
                cacCredentialPort?.wipeCacMcpPassword()
                apiKeyManager.clearAll()
                searchToolSettingsSyncQueue.clearAll()
                deleteLocalMediaFiles()
                studioRepository.clearInMemoryCaches()
                FirestoreSyncStateStore(preferencesDataStore).clearAll()
                preferencesDataStore.edit { prefs ->
                    prefs.remove(stringPreferencesKey("vault_local_salt"))
                    prefs.remove(stringPreferencesKey("vault_local_verification"))
                    prefs.remove(stringPreferencesKey("vault_local_wrapped_dek"))
                }
            }
        }

        override suspend fun clearUserContent() {
            database.cleanupDao().clearUserContent()
            withContext(Dispatchers.IO) {
                clearSearchKeys()
                deleteLocalMediaFiles()
                studioRepository.clearInMemoryCaches()
            }
        }

        private fun deleteLocalMediaFiles() {
            File(context.filesDir, "chat-images").deleteRecursively()
            File(context.filesDir, LIBRARY_FILES_DIR).deleteRecursively()
            File(context.filesDir, LIBRARY_PREVIEWS_DIR).deleteRecursively()
            context.filesDir
                .listFiles()
                ?.filter { it.name.startsWith("studio_") }
                ?.forEach { it.deleteRecursively() }
            File(context.cacheDir, "studio_ephemeral").deleteRecursively()
        }

        private suspend fun clearSearchKeys() {
            ApiKeyManager.let {
                apiKeyManager.delete(it.TAVILY_SEARCH_ALIAS)
                apiKeyManager.delete(it.EXA_SEARCH_ALIAS)
                apiKeyManager.delete(it.X_SEARCH_ALIAS)
            }
            apiKeyManager.clearAllPending()
        }

        override suspend fun deleteAllArtifacts() {
            val purgeCutoffMillis = System.currentTimeMillis()
            database.cleanupDao().deleteLibraryItemsBySourceKind("DOCGEN")
            // WorkManager enqueue is thread-safe and async internally.
            syncTrigger.triggerCloudArtifactsPurge(purgeCutoffMillis)
        }
    }
