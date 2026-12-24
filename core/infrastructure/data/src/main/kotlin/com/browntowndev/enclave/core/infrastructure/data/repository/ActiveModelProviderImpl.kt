package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActiveModelProviderImpl
    // ENC-943 (LongParameterList, 9 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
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
        private val observeProvidedRoster: ObserveProvidedRosterUseCase,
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

            if (defaultAssignment.source == ModelSource.PROVIDED) {
                val catalogId = defaultAssignment.providedModelId ?: return null
                return buildProvidedConfiguration(
                    catalogId = catalogId,
                    displayName =
                        findProvidedModel(catalogId)?.displayName ?: catalogId,
                )
            }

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
                is ChatModelOverride.Provided -> loadProvidedConfiguration(override)
            }

        private fun loadProvidedConfiguration(
            override: ChatModelOverride.Provided,
        ): ActiveModelConfiguration =
            buildProvidedConfiguration(
                catalogId = override.configId.value,
                displayName = override.displayName.takeIf { it.isNotBlank() }
                    ?: findProvidedModel(override.configId.value)?.displayName
                    ?: override.configId.value,
            )

        // Resolves through the merged snapshot (ENC-1043 R1): live
        // rows when fetched, Remote Config roster otherwise. An
        // inward dependency from infrastructure:data to the
        // application-layer use case is legal.
        private fun findProvidedModel(modelId: String?): ProvidedRosterModel? =
            observeProvidedRoster.current().roster.firstOrNull { it.modelId == modelId }

        private fun buildProvidedConfiguration(
            catalogId: String,
            displayName: String,
        ): ActiveModelConfiguration {
            val catalogModel = findProvidedModel(catalogId)
            return ActiveModelConfiguration(
                id = ProvidedModelConfigurationId(catalogId),
                isLocal = false,
                name = displayName,
                modelId = catalogId,
                systemPrompt = null,
                isMultimodal = catalogModel?.isMultimodal ?: false,
                reasoningEffort = null,
                temperature = null,
                topK = null,
                topP = null,
                maxTokens = null,
                minP = null,
                repetitionPenalty = null,
                contextWindow = null,
                thinkingEnabled = false,
                isProvided = true,
            )
        }
    }
