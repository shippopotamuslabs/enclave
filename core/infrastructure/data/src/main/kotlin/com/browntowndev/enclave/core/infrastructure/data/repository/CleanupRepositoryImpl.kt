package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.browntowndev.enclave.application.port.repository.CleanupPort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncStateStore
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.sync.SearchToolSettingsSyncQueue
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

class CleanupRepositoryImpl
    // ENC-943 (LongParameterList, 8 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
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
    ) : CleanupPort {
        override suspend fun clearAllData() {
            // cancelAllSyncWork is thread-safe WorkManager API (async internally);
            // clearPending is in-memory state plus a suspending DataStore edit
            // (DataStore owns its IO). Neither blocks the caller on disk IO.
            syncTrigger.cancelAllSyncWork()
            embeddingRegenerationCoordinator.clearPending()
            // Room owns its dispatcher: the DAO call stays outside IO, in its
            // original position between the surrounding statements.
            database.cleanupDao().clearUserData()
            withContext(Dispatchers.IO) {
                apiKeyManager.clearAll()
                searchToolSettingsSyncQueue.clearAll()
                deleteLocalMediaFiles()
                studioRepository.clearInMemoryCaches()
                FirestoreSyncStateStore(preferencesDataStore).clearAll()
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
            database.cleanupDao().deleteDocuments()
            // WorkManager enqueue is thread-safe and async internally.
            syncTrigger.triggerCloudArtifactsPurge(purgeCutoffMillis)
        }
    }
