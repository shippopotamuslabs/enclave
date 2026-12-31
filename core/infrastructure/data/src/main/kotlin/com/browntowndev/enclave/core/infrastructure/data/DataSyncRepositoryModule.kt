package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.content.LegacyCloudDocRewritePort
import com.browntowndev.enclave.application.port.repository.SyncOrchestratorPort
import com.browntowndev.enclave.application.port.update.UpdateCheckPreferencesPort
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreLegacyCloudRewriter
import com.browntowndev.enclave.application.port.update.UpdateMetadataPort
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncOrchestratorImpl
import com.browntowndev.enclave.core.infrastructure.data.update.DataStoreUpdateCheckPreferences
import com.browntowndev.enclave.core.infrastructure.data.update.GitHubLatestReleaseClient
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Sync, embedding-progress, and update bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataSyncRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindSyncOrchestrator(impl: SyncOrchestratorImpl): SyncOrchestratorPort

    @Binds
    @Singleton
    abstract fun bindEmbeddingProgressPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingProgressManager,
    ): com.browntowndev.enclave.application.port.repository.EmbeddingProgressPort

    @Binds
    @Singleton
    abstract fun bindUpdateMetadataPort(impl: GitHubLatestReleaseClient): UpdateMetadataPort

    @Binds
    @Singleton
    abstract fun bindUpdateCheckPreferencesPort(impl: DataStoreUpdateCheckPreferences): UpdateCheckPreferencesPort

    @Binds
    @Singleton
    abstract fun bindLegacyCloudDocRewritePort(impl: FirestoreLegacyCloudRewriter): LegacyCloudDocRewritePort
}
