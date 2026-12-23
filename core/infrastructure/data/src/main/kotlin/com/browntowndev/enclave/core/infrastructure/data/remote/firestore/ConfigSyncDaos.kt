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
    // ENC-943 (LongParameterList, 10 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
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
