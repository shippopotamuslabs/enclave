package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.UtilityModelsDao
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ConfigSyncDaos
    // ENC-1433: Hilt-assembled DAO holder; each parameter is a distinct DAO binding the sync layer reads through this holder.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        val memoriesDao: MemoriesDao,
        val ttsProviderDao: TtsProviderDao,
        val liveVoiceProviderDao: LiveVoiceProviderDao,
        val mediaProviderDao: MediaProviderDao,
        val apiModelConfigurationsDao: ApiModelConfigurationsDao,
        val localModelsDao: LocalModelsDao,
        val apiCredentialsDao: ApiCredentialsDao,
        val localModelConfigurationsDao: LocalModelConfigurationsDao,
        val defaultModelsDao: DefaultModelsDao,
        val utilityModelsDao: UtilityModelsDao,
    )
