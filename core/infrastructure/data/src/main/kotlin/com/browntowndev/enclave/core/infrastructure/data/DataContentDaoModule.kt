package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.UtilityModelsDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Model and content DAO providers. Moved unchanged from DataModule (ENC-797).
 * Provider-config DAOs live in [DataProviderDaoModule], library DAOs in
 * [DataLibraryDaoModule], and profile DAOs in [DataProfileDaoModule].
 */
@Module
@InstallIn(SingletonComponent::class)
object DataContentDaoModule {
    @Provides
    fun provideLocalModelsDao(database: EnclaveDatabase): LocalModelsDao = database.localModelsDao()

    @Provides
    fun provideUtilityModelsDao(database: EnclaveDatabase): UtilityModelsDao = database.utilityModelsDao()

    @Provides
    fun provideLocalModelConfigurationsDao(database: EnclaveDatabase): LocalModelConfigurationsDao = database.localModelConfigurationsDao()

    @Provides
    fun provideApiModelConfigurationsDao(database: EnclaveDatabase): ApiModelConfigurationsDao = database.apiModelConfigurationsDao()

    @Provides
    fun provideMemoriesDao(database: EnclaveDatabase): MemoriesDao = database.memoriesDao()

    @Provides
    fun provideDefaultModelsDao(database: EnclaveDatabase): DefaultModelsDao = database.defaultModelsDao()

    @Provides
    fun provideEmbeddingDao(database: EnclaveDatabase): EmbeddingDao = database.embeddingDao()

    @Provides
    fun provideCleanupDao(database: EnclaveDatabase): CleanupDao = database.cleanupDao()
}
