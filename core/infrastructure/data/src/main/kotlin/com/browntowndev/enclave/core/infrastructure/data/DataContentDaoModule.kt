package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.DocumentDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileAnalysisRunDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.local.StudioAlbumDao
import com.browntowndev.enclave.core.infrastructure.data.local.StudioMediaDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.UtilityModelsDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Model, studio, and profile DAO providers. Moved unchanged from DataModule (ENC-797).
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
    fun provideApiCredentialsDao(database: EnclaveDatabase): ApiCredentialsDao = database.apiCredentialsDao()

    @Provides
    fun provideDefaultModelsDao(database: EnclaveDatabase): DefaultModelsDao = database.defaultModelsDao()

    @Provides
    fun provideEmbeddingDao(database: EnclaveDatabase): EmbeddingDao = database.embeddingDao()

    @Provides
    fun provideTtsProviderDao(database: EnclaveDatabase): TtsProviderDao = database.ttsProviderDao()

    @Provides
    fun provideLiveVoiceProviderDao(database: EnclaveDatabase): LiveVoiceProviderDao = database.liveVoiceProviderDao()

    @Provides
    fun provideMediaProviderDao(database: EnclaveDatabase): MediaProviderDao = database.mediaProviderDao()

    @Provides
    fun provideStudioMediaDao(database: EnclaveDatabase): StudioMediaDao = database.studioMediaDao()

    @Provides
    fun provideStudioAlbumDao(database: EnclaveDatabase): StudioAlbumDao = database.studioAlbumDao()

    @Provides
    fun provideDocumentDao(database: EnclaveDatabase): DocumentDao = database.documentDao()

    @Provides
    fun provideCleanupDao(database: EnclaveDatabase): CleanupDao = database.cleanupDao()

    @Provides
    fun provideProfileCorpusDao(
        database: EnclaveDatabase,
        healer: SensitivePersistenceSelfHealer,
        readRepairApplier: SensitiveRoomRepairSink,
    ): ProfileCorpusDao = EncryptingProfileCorpusDao(database.profileCorpusDao(), healer, readRepairApplier)

    @Provides
    fun provideProfileFindingsDao(
        database: EnclaveDatabase,
        healer: SensitivePersistenceSelfHealer,
        readRepairApplier: SensitiveRoomRepairSink,
    ): ProfileFindingsDao = EncryptingProfileFindingsDao(database.profileFindingsDao(), healer, readRepairApplier)

    @Provides
    fun provideProfileAnalysisRunDao(database: EnclaveDatabase): ProfileAnalysisRunDao = database.profileAnalysisRunDao()
}
