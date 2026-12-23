package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActiveModelProviderImpl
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
        @Suppress("ReturnCount")
        override suspend fun getActiveConfiguration(modelType: ModelType): ActiveModelConfiguration? {
            val defaultAssignment = defaultModelRepository.getDefault(modelType) ?: return null

            val localConfigId = defaultAssignment.localConfigId
            if (localConfigId != null) {
                return loadLocalDefaultConfiguration(localConfigId)
            }

            val apiConfigId = defaultAssignment.apiConfigId
            if (apiConfigId != null) {
                return loadApiDefaultConfiguration(apiConfigId, modelType)
            }

            val mediaProviderId = defaultAssignment.mediaProviderId
            if (mediaProviderId != null) {
                return loadMediaDefaultConfiguration(mediaProviderId)
            }

            val ttsProviderId = defaultAssignment.ttsProviderId
            if (ttsProviderId != null) {
                return loadTtsDefaultConfiguration(ttsProviderId)
            }

            return null
        }

        private suspend fun loadLocalDefaultConfiguration(localConfigId: LocalModelConfigurationId): ActiveModelConfiguration? {
            val config = localConfigsDao.getById(localConfigId) ?: return null
            val model = localModelsDao.getById(config.localModelId) ?: return null
            return ActiveModelConfiguration(
                id = config.id,
                isLocal = true,
                name = model.displayName,
                modelId = model.localFilename,
                systemPrompt =
                    config.systemPrompt?.let {
                        decryptStringOrNull(
                            it,
                            AadContext("LocalModelConfigurationEntity", "systemPrompt", config.id.value).toBytes(),
                        )
                    },
                isMultimodal = model.isMultimodal,
                reasoningEffort = null,
                temperature = config.temperature,
                topK = config.topK,
                topP = config.topP,
                maxTokens = config.maxTokens,
                minP = config.minP,
                repetitionPenalty = config.repetitionPenalty,
                contextWindow = config.contextWindow,
                thinkingEnabled = config.thinkingEnabled,
                reasoningBudget = config.reasoningBudget,
                maxTokensDisabled = false,
                temperatureDisabled = false,
                topPDisabled = false,
                topKDisabled = false,
                minPDisabled = false,
                frequencyPenaltyDisabled = false,
                presencePenaltyDisabled = false,
                localModelFormat = model.modelFileFormat,
                apiProvider = null,
            )
        }

        private suspend fun loadApiDefaultConfiguration(
            apiConfigId: ApiModelConfigurationId,
            modelType: ModelType,
        ): ActiveModelConfiguration? {
            val config = apiConfigsDao.getById(apiConfigId) ?: return null
            val credentials = apiCredentialsDao.getById(config.apiCredentialsId) ?: return null
            return ActiveModelConfiguration(
                id = config.id,
                isLocal = false,
                name =
                    decryptRequired(
                        config.displayName,
                        AadContext("ApiModelConfigurationEntity", "displayName", config.id.value).toBytes(),
                        modelType,
                    ),
                modelId = config.modelId,
                systemPrompt =
                    decryptRequired(
                        config.systemPrompt,
                        AadContext("ApiModelConfigurationEntity", "systemPrompt", config.id.value).toBytes(),
                        modelType,
                    ),
                isMultimodal = config.isMultimodal,
                reasoningEffort =
                    config.reasoningEffort?.let {
                        com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
                            .fromWireValue(it)
                    },
                temperature = config.temperature,
                topK = config.topK,
                topP = config.topP,
                maxTokens = config.maxTokens,
                minP = null, // API models might not have minP
                repetitionPenalty = null, // API models might not have repetitionPenalty
                contextWindow = config.contextWindow,
                thinkingEnabled = config.reasoningEffort != null,
                maxTokensDisabled = config.maxTokensDisabled,
                temperatureDisabled = config.temperatureDisabled,
                topPDisabled = config.topPDisabled,
                topKDisabled = config.topKDisabled,
                minPDisabled = config.minPDisabled,
                frequencyPenaltyDisabled = config.frequencyPenaltyDisabled,
                presencePenaltyDisabled = config.presencePenaltyDisabled,
                localModelFormat = null,
                apiProvider = credentials.provider,
                apiModelPricing =
                    ApiModelSavedPricing(
                        promptUsdPerMillion = config.promptPriceUsdPerMillion,
                        completionUsdPerMillion = config.completionPriceUsdPerMillion,
                        cachedPromptUsdPerMillion = config.cachedPromptPriceUsdPerMillion,
                    ).takeIf { it.hasPromptAndCompletionRates() },
                apiBaseUrl = credentials.baseUrl ?: credentials.provider.defaultBaseUrl(),
                includeReasoningContentOnRequest = config.includeReasoningContentOnRequest,
            )
        }

        private suspend fun loadMediaDefaultConfiguration(mediaProviderId: MediaProviderId): ActiveModelConfiguration? {
            val provider = mediaProviderDao.getMediaProvider(mediaProviderId.value) ?: return null
            val decryptedName = decryptStringOrNull(
                provider.displayName,
                AadContext("MediaProviderEntity", "displayName", provider.id).toBytes()
            ) ?: provider.displayName
            val decryptedModelName = provider.modelName?.let {
                decryptStringOrNull(
                    it,
                    AadContext("MediaProviderEntity", "modelName", provider.id).toBytes()
                )
            } ?: ""
            return ActiveModelConfiguration(
                id = com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId(provider.id),
                isLocal = false,
                name = decryptedName,
                modelId = decryptedModelName,
                systemPrompt = null,
                apiProvider = provider.provider,
                apiBaseUrl = provider.baseUrl ?: provider.provider.defaultBaseUrl(),
                thinkingEnabled = false,
                temperature = null,
                topP = null,
                topK = null,
                maxTokens = null,
                minP = null,
                repetitionPenalty = null,
                contextWindow = null,
            )
        }

        private suspend fun loadTtsDefaultConfiguration(ttsProviderId: TtsProviderId): ActiveModelConfiguration? {
            val provider = ttsProviderDao.getTtsProvider(ttsProviderId.value) ?: return null
            val decryptedName = decryptStringOrNull(
                provider.displayName,
                AadContext("TtsProviderEntity", "displayName", provider.id).toBytes()
            ) ?: provider.displayName
            val decryptedVoiceName = decryptStringOrNull(
                provider.voiceName,
                AadContext("TtsProviderEntity", "voiceName", provider.id).toBytes()
            ) ?: provider.voiceName
            return ActiveModelConfiguration(
                id = com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId(provider.id),
                isLocal = false,
                name = decryptedName,
                modelId = decryptedVoiceName,
                systemPrompt = null,
                apiProvider = provider.provider,
                apiBaseUrl = provider.baseUrl ?: provider.provider.defaultBaseUrl(),
                thinkingEnabled = false,
                temperature = null,
                topP = null,
                topK = null,
                maxTokens = null,
                minP = null,
                repetitionPenalty = null,
                contextWindow = null,
            )
        }

        override suspend fun getActiveConfigurationByOverride(override: ChatModelOverride): ActiveModelConfiguration? =
            when (override) {
                is ChatModelOverride.Local -> loadLocalConfiguration(override)
                is ChatModelOverride.Api -> loadApiConfiguration(override)
            }

        private suspend fun loadLocalConfiguration(override: ChatModelOverride.Local): ActiveModelConfiguration? {
            val config = localConfigsDao.getById(override.configId)
            val model = config?.let { localModelsDao.getById(it.localModelId) }
            return ActiveModelConfiguration(
                id = override.configId,
                isLocal = true,
                name = model?.displayName?.takeIf { it.isNotBlank() } ?: override.displayName,
                modelId = model?.localFilename ?: "",
                systemPrompt =
                    config?.systemPrompt?.let {
                        decryptStringOrNull(
                            it,
                            AadContext("LocalModelConfigurationEntity", "systemPrompt", override.configId.value).toBytes(),
                        )
                    },
                isMultimodal = model?.isMultimodal ?: false,
                reasoningEffort = null,
                temperature = config?.temperature,
                topK = config?.topK,
                topP = config?.topP,
                maxTokens = config?.maxTokens,
                minP = config?.minP,
                repetitionPenalty = config?.repetitionPenalty,
                contextWindow = config?.contextWindow,
                thinkingEnabled = config?.thinkingEnabled ?: false,
                reasoningBudget = config?.reasoningBudget,
                maxTokensDisabled = false,
                temperatureDisabled = false,
                topPDisabled = false,
                topKDisabled = false,
                minPDisabled = false,
                frequencyPenaltyDisabled = false,
                presencePenaltyDisabled = false,
                localModelFormat = model?.modelFileFormat,
                apiProvider = null,
            )
        }

        private data class ApiDisabledFlags(
            val maxTokensDisabled: Boolean,
            val temperatureDisabled: Boolean,
            val topPDisabled: Boolean,
            val topKDisabled: Boolean,
            val minPDisabled: Boolean,
            val frequencyPenaltyDisabled: Boolean,
            val presencePenaltyDisabled: Boolean,
        )

        private fun apiDisabledFlags(config: ApiModelConfigurationEntity?): ApiDisabledFlags =
            ApiDisabledFlags(
                maxTokensDisabled = config?.maxTokensDisabled ?: false,
                temperatureDisabled = config?.temperatureDisabled ?: false,
                topPDisabled = config?.topPDisabled ?: false,
                topKDisabled = config?.topKDisabled ?: false,
                minPDisabled = config?.minPDisabled ?: false,
                frequencyPenaltyDisabled = config?.frequencyPenaltyDisabled ?: false,
                presencePenaltyDisabled = config?.presencePenaltyDisabled ?: false,
            )

        private fun apiOverrideName(
            config: ApiModelConfigurationEntity?,
            override: ChatModelOverride.Api,
        ): String =
            config
                ?.let {
                    decryptStringOrNull(
                        it.displayName,
                        AadContext("ApiModelConfigurationEntity", "displayName", override.configId.value).toBytes(),
                    )
                }?.takeIf { it.isNotBlank() }
                ?: override.displayName

        private fun apiOverrideSystemPrompt(
            config: ApiModelConfigurationEntity?,
            override: ChatModelOverride.Api,
        ): String? =
            config?.systemPrompt?.let {
                decryptStringOrNull(
                    it,
                    AadContext("ApiModelConfigurationEntity", "systemPrompt", override.configId.value).toBytes(),
                )
            }

        private fun apiOverrideReasoningEffort(config: ApiModelConfigurationEntity?): ApiReasoningEffort? =
            config?.reasoningEffort?.let { ApiReasoningEffort.fromWireValue(it) }

        private fun apiOverridePricing(config: ApiModelConfigurationEntity?): ApiModelSavedPricing? =
            config?.let {
                ApiModelSavedPricing(
                    promptUsdPerMillion = it.promptPriceUsdPerMillion,
                    completionUsdPerMillion = it.completionPriceUsdPerMillion,
                    cachedPromptUsdPerMillion = it.cachedPromptPriceUsdPerMillion,
                ).takeIf { p -> p.hasPromptAndCompletionRates() }
            }

        private fun apiOverrideBaseUrl(credentials: ApiCredentialsEntity?): String? =
            credentials?.baseUrl ?: credentials?.provider?.defaultBaseUrl()

        private suspend fun loadApiConfiguration(override: ChatModelOverride.Api): ActiveModelConfiguration? {
            val config = apiConfigsDao.getById(override.configId)
            val credentials = config?.let { apiCredentialsDao.getById(it.apiCredentialsId) }
            val disabledFlags = apiDisabledFlags(config)
            return ActiveModelConfiguration(
                id = override.configId,
                isLocal = false,
                name = apiOverrideName(config = config, override = override),
                modelId = config?.modelId ?: "",
                systemPrompt = apiOverrideSystemPrompt(config = config, override = override),
                isMultimodal = config?.isMultimodal ?: false,
                reasoningEffort = apiOverrideReasoningEffort(config),
                temperature = config?.temperature,
                topK = config?.topK,
                topP = config?.topP,
                maxTokens = config?.maxTokens,
                minP = null,
                repetitionPenalty = null,
                contextWindow = config?.contextWindow,
                thinkingEnabled = config?.reasoningEffort != null,
                maxTokensDisabled = disabledFlags.maxTokensDisabled,
                temperatureDisabled = disabledFlags.temperatureDisabled,
                topPDisabled = disabledFlags.topPDisabled,
                topKDisabled = disabledFlags.topKDisabled,
                minPDisabled = disabledFlags.minPDisabled,
                frequencyPenaltyDisabled = disabledFlags.frequencyPenaltyDisabled,
                presencePenaltyDisabled = disabledFlags.presencePenaltyDisabled,
                localModelFormat = null,
                apiProvider = credentials?.provider,
                apiModelPricing = apiOverridePricing(config),
                apiBaseUrl = apiOverrideBaseUrl(credentials),
                includeReasoningContentOnRequest = config?.includeReasoningContentOnRequest ?: false,
            )
        }

        private fun decryptRequired(
            stored: String,
            aad: ByteArray,
            modelType: ModelType,
        ): String =
            decryptStringOrNull(stored, aad)
                ?: throw ActiveModelConfigurationDecryptException(modelType)

        private fun decryptStringOrNull(
            stored: String,
            aad: ByteArray,
        ): String? = runCatching { localEncryption.decryptString(stored, aad) }.getOrNull()
    }
