package com.browntowndev.enclave.core.infrastructure.data

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Profile export and analysis bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataProfileRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindProfileExportStorage(
        impl: com.browntowndev.enclave.core.infrastructure.data.profile.AndroidProfileExportStorage,
    ): com.browntowndev.enclave.application.port.profile.ProfileExportStoragePort

    @Binds
    @Singleton
    abstract fun bindProfileExportIngestionPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.profile.ProfileExportIngestionService,
    ): com.browntowndev.enclave.application.port.profile.ProfileExportIngestionPort

    @Binds
    @Singleton
    abstract fun bindConversationCorpusScorerPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.profile.ProfileCorpusScorerImpl,
    ): com.browntowndev.enclave.application.port.profile.ConversationCorpusScorerPort

    @Binds
    @Singleton
    abstract fun bindProfileAnalysisPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.profile.analysis.ProfileAnalysisManager,
    ): com.browntowndev.enclave.application.port.profile.ProfileAnalysisPort
}
