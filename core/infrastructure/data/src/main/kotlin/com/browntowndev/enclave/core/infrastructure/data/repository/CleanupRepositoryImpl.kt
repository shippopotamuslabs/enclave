package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncStateStore
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.sync.SearchToolSettingsSyncQueue
import com.browntowndev.enclave.application.port.repository.CleanupPort
import com.browntowndev.enclave.application.port.repository.StudioPort
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

class CleanupRepositoryImpl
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
    ) : CleanupPort {
        override suspend fun clearAllData() {
            withContext(Dispatchers.IO) {
                syncTrigger.cancelAllSyncWork()
                embeddingRegenerationCoordinator.clearPending()
                database.cleanupDao().clearUserData()
                apiKeyManager.clearAll()
                searchToolSettingsSyncQueue.clearAll()
                deleteLocalMediaFiles()
                studioRepository.clearInMemoryCaches()
                FirestoreSyncStateStore(preferencesDataStore).clearAll()
            }
        }

        override suspend fun clearUserContent() {
            withContext(Dispatchers.IO) {
                database.cleanupDao().clearUserContent()
                clearSearchKeys()
                deleteLocalMediaFiles()
                studioRepository.clearInMemoryCaches()
            }
        }

        private fun deleteLocalMediaFiles() {
            File(context.filesDir, "chat-images").deleteRecursively()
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
            withContext(Dispatchers.IO) {
                database.cleanupDao().deleteDocuments()
                syncTrigger.triggerCloudArtifactsPurge(purgeCutoffMillis)
            }
        }
    }
