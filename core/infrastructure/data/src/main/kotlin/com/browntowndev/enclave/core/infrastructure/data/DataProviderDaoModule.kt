package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Provider-configuration DAO providers: API credentials and the TTS,
 * live-voice, and media provider settings rows.
 */
@Module
@InstallIn(SingletonComponent::class)
object DataProviderDaoModule {
    @Provides
    fun provideApiCredentialsDao(database: EnclaveDatabase): ApiCredentialsDao = database.apiCredentialsDao()

    @Provides
    fun provideTtsProviderDao(database: EnclaveDatabase): TtsProviderDao = database.ttsProviderDao()

    @Provides
    fun provideLiveVoiceProviderDao(database: EnclaveDatabase): LiveVoiceProviderDao = database.liveVoiceProviderDao()

    @Provides
    fun provideMediaProviderDao(database: EnclaveDatabase): MediaProviderDao = database.mediaProviderDao()
}
