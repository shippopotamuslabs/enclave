package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActiveModelProviderImpl
    // ENC-943 (LongParameterList, 8 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val defaultModelRepository: DefaultModelPort,
        private val localModelsDao: LocalModelsDao,
        private val localConfigsDao: LocalModelConfigurationsDao,
        private val apiCredentialsDao: ApiCredentialsDao,
        private val apiConfigsDao: ApiModelConfigurationsDao,
        private val mediaProviderDao: MediaProviderDao,
        private val ttsProviderDao: TtsProviderDao,
        private val localEncryption: LocalDataEncryptionService,
    ) : ActiveModelProviderPort {
        private val delegate =
            ActiveModelProviderImplDelegate(
                localModelsDao = localModelsDao,
                localConfigsDao = localConfigsDao,
                mediaProviderDao = mediaProviderDao,
                ttsProviderDao = ttsProviderDao,
                localEncryption = localEncryption,
            )
        private val apiDelegate =
            ActiveModelProviderImplApiDelegate(
                apiCredentialsDao = apiCredentialsDao,
                apiConfigsDao = apiConfigsDao,
                delegate = delegate,
            )

        @Suppress("ReturnCount")
        override suspend fun getActiveConfiguration(modelType: ModelType): ActiveModelConfiguration? {
            val defaultAssignment = defaultModelRepository.getDefault(modelType) ?: return null

            val localConfigId = defaultAssignment.localConfigId
            if (localConfigId != null) {
                return delegate.loadLocalDefaultConfiguration(localConfigId)
            }

            val apiConfigId = defaultAssignment.apiConfigId
            if (apiConfigId != null) {
                return apiDelegate.loadApiDefaultConfiguration(apiConfigId, modelType)
            }

            val mediaProviderId = defaultAssignment.mediaProviderId
            if (mediaProviderId != null) {
                return delegate.loadMediaDefaultConfiguration(mediaProviderId)
            }

            val ttsProviderId = defaultAssignment.ttsProviderId
            if (ttsProviderId != null) {
                return delegate.loadTtsDefaultConfiguration(ttsProviderId)
            }

            return null
        }

        override suspend fun getActiveConfigurationByOverride(override: ChatModelOverride): ActiveModelConfiguration? =
            when (override) {
                is ChatModelOverride.Local -> delegate.loadLocalConfiguration(override)
                is ChatModelOverride.Api -> apiDelegate.loadApiConfiguration(override)
            }
    }
