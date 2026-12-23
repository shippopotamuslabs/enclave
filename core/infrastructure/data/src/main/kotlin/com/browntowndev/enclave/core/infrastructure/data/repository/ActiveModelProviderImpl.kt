package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelEntity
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
import com.browntowndev.enclave.domain.model.inference.ApiProvider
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
            return buildLocalConfiguration(
                id = config.id,
                displayName = model.displayName,
                modelId = model.localFilename,
                systemPrompt =
                    config.systemPrompt?.let {
                        decryptStringOrNull(
                            it,
                            AadContext("LocalModelConfigurationEntity", "systemPrompt", config.id.value).toBytes(),
                        )
                    },
                config = config,
                model = model,
            )
        }

        /**
         * Shared local-kind construction for the default and override paths.
         * Callers resolve [displayName]/[modelId]/[systemPrompt] (and the
         * default path's null guards) so per-path decrypt and fallback
         * semantics stay exactly as they were; every other field derives
         * from the nullable [config]/[model] the same way on both paths.
         */
        private fun buildLocalConfiguration(
            id: LocalModelConfigurationId,
            displayName: String,
            modelId: String,
            systemPrompt: String?,
            config: LocalModelConfigurationEntity?,
            model: LocalModelEntity?,
        ): ActiveModelConfiguration =
            ActiveModelConfiguration(
                id = id,
                isLocal = true,
                name = displayName,
                modelId = modelId,
                systemPrompt = systemPrompt,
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

        private suspend fun loadApiDefaultConfiguration(
            apiConfigId: ApiModelConfigurationId,
            modelType: ModelType,
        ): ActiveModelConfiguration? {
            val config = apiConfigsDao.getById(apiConfigId) ?: return null
            val credentials = apiCredentialsDao.getById(config.apiCredentialsId) ?: return null
            return buildApiConfiguration(
                id = config.id,
                displayName =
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
                config = config,
                credentials = credentials,
            )
        }

        /**
         * Shared API-kind construction for the default and override paths.
         * Callers resolve [displayName]/[modelId]/[systemPrompt] — the
         * default path via throwing decryptRequired, the override path via
         * null-tolerant fallbacks — and keep their own null guards; every
         * other field derives from the nullable [config]/[credentials] the
         * same way on both paths (non-null on the default path, where the
         * values therefore match the former direct reads exactly).
         */
        private fun buildApiConfiguration(
            id: ApiModelConfigurationId,
            displayName: String,
            modelId: String,
            systemPrompt: String?,
            config: ApiModelConfigurationEntity?,
            credentials: ApiCredentialsEntity?,
        ): ActiveModelConfiguration {
            val disabledFlags = apiDisabledFlags(config)
            return ActiveModelConfiguration(
                id = id,
                isLocal = false,
                name = displayName,
                modelId = modelId,
                systemPrompt = systemPrompt,
                isMultimodal = config?.isMultimodal ?: false,
                reasoningEffort = apiOverrideReasoningEffort(config),
                temperature = config?.temperature,
                topK = config?.topK,
                topP = config?.topP,
                maxTokens = config?.maxTokens,
                minP = null, // API models might not have minP
                repetitionPenalty = null, // API models might not have repetitionPenalty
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
            return buildMediaTtsConfiguration(
                id = ApiModelConfigurationId(provider.id),
                displayName = decryptedName,
                modelId = decryptedModelName,
                apiProvider = provider.provider,
                baseUrl = provider.baseUrl,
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
            return buildMediaTtsConfiguration(
                id = ApiModelConfigurationId(provider.id),
                displayName = decryptedName,
                modelId = decryptedVoiceName,
                apiProvider = provider.provider,
                baseUrl = provider.baseUrl,
            )
        }

        /**
         * Shared construction for the media and TTS default paths, which
         * differ only in which decrypted secondary field becomes the model
         * id (media modelName, TTS voiceName — resolved, with each path's
         * own fallback, by the callers).
         */
        private fun buildMediaTtsConfiguration(
            id: ApiModelConfigurationId,
            displayName: String,
            modelId: String,
            apiProvider: ApiProvider,
            baseUrl: String?,
        ): ActiveModelConfiguration =
            ActiveModelConfiguration(
                id = id,
                isLocal = false,
                name = displayName,
                modelId = modelId,
                systemPrompt = null,
                apiProvider = apiProvider,
                apiBaseUrl = baseUrl ?: apiProvider.defaultBaseUrl(),
                thinkingEnabled = false,
                temperature = null,
                topP = null,
                topK = null,
                maxTokens = null,
                minP = null,
                repetitionPenalty = null,
                contextWindow = null,
            )

        override suspend fun getActiveConfigurationByOverride(override: ChatModelOverride): ActiveModelConfiguration? =
            when (override) {
                is ChatModelOverride.Local -> loadLocalConfiguration(override)
                is ChatModelOverride.Api -> loadApiConfiguration(override)
            }

        private suspend fun loadLocalConfiguration(override: ChatModelOverride.Local): ActiveModelConfiguration? {
            val config = localConfigsDao.getById(override.configId)
            val model = config?.let { localModelsDao.getById(it.localModelId) }
            return buildLocalConfiguration(
                id = override.configId,
                displayName = model?.displayName?.takeIf { it.isNotBlank() } ?: override.displayName,
                modelId = model?.localFilename ?: "",
                systemPrompt =
                    config?.systemPrompt?.let {
                        decryptStringOrNull(
                            it,
                            AadContext("LocalModelConfigurationEntity", "systemPrompt", override.configId.value).toBytes(),
                        )
                    },
                config = config,
                model = model,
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
            return buildApiConfiguration(
                id = override.configId,
                displayName = apiOverrideName(config = config, override = override),
                modelId = config?.modelId ?: "",
                systemPrompt = apiOverrideSystemPrompt(config = config, override = override),
                config = config,
                credentials = credentials,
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
