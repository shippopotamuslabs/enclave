package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationStorePort
import com.browntowndev.enclave.application.port.profile.ProfileAnalysisRunnerPort
import com.browntowndev.enclave.application.port.repository.MessageFileCloudSyncPort
import com.browntowndev.enclave.application.port.repository.StudioMediaCloudSyncPort
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationEnqueueAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationStoreAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.FirebaseCloudStorageAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.MessageFileCloudSyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.StudioMediaCloudSyncAdapter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Cloud sync and embedding-regeneration providers. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
object DataSyncProvidesModule {
    @Provides
    @Singleton
    fun provideCloudStoragePort(adapter: FirebaseCloudStorageAdapter): CloudStoragePort = adapter

    @Provides
    @Singleton
    fun provideStudioMediaCloudSyncPort(adapter: StudioMediaCloudSyncAdapter): StudioMediaCloudSyncPort = adapter

    @Provides
    @Singleton
    fun provideMessageFileCloudSyncPort(adapter: MessageFileCloudSyncAdapter): MessageFileCloudSyncPort = adapter

    @Provides
    @Singleton
    fun provideEmbeddingRegenerationStorePort(adapter: EmbeddingRegenerationStoreAdapter): EmbeddingRegenerationStorePort = adapter

    @Provides
    @Singleton
    fun provideEmbeddingRegenerationEnqueuePort(adapter: EmbeddingRegenerationEnqueueAdapter): EmbeddingRegenerationEnqueuePort = adapter

    @Provides
    @Singleton
    fun provideProfileAnalysisRunnerPort(
        orchestrator: com.browntowndev.enclave.core.infrastructure.data.profile.analysis.ProfileAnalysisOrchestrator,
    ): ProfileAnalysisRunnerPort = orchestrator
}
