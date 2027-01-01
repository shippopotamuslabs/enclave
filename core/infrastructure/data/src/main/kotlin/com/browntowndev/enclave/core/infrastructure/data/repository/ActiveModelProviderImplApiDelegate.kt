package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
import com.browntowndev.enclave.domain.model.inference.ModelType

internal class ActiveModelProviderImplApiDelegate(
    private val apiCredentialsDao: ApiCredentialsDao,
    private val apiConfigsDao: ApiModelConfigurationsDao,
    private val delegate: ActiveModelProviderImplDelegate,
) {
    internal data class ApiDisabledFlags(
        val maxTokensDisabled: Boolean,
        val temperatureDisabled: Boolean,
        val topPDisabled: Boolean,
        val topKDisabled: Boolean,
        val minPDisabled: Boolean,
        val frequencyPenaltyDisabled: Boolean,
        val presencePenaltyDisabled: Boolean,
    )

    suspend fun loadApiDefaultConfiguration(
        apiConfigId: ApiModelConfigurationId,
        modelType: ModelType,
    ): ActiveModelConfiguration? {
        val config = apiConfigsDao.getById(apiConfigId) ?: return null
        val credentials = apiCredentialsDao.getById(config.apiCredentialsId) ?: return null
        return buildApiConfiguration(
            id = config.id,
            display =
                ActiveModelDisplayFields(
                    displayName =
                        delegate.decryptRequired(
                            config.displayName,
                            AadContext("ApiModelConfigurationEntity", "displayName", config.id.value).toBytes(),
                            modelType,
                        ),
                    modelId = config.modelId,
                    systemPrompt =
                        delegate.decryptRequired(
                            config.systemPrompt,
                            AadContext("ApiModelConfigurationEntity", "systemPrompt", config.id.value).toBytes(),
                            modelType,
                        ),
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
    fun buildApiConfiguration(
        id: ApiModelConfigurationId,
        display: ActiveModelDisplayFields,
        config: ApiModelConfigurationEntity?,
        credentials: ApiCredentialsEntity?,
    ): ActiveModelConfiguration {
        val disabledFlags = apiDisabledFlags(config)
        return ActiveModelConfiguration(
            id = id,
            isLocal = false,
            name = display.displayName,
            modelId = display.modelId,
            systemPrompt = display.systemPrompt,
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

    fun apiDisabledFlags(config: ApiModelConfigurationEntity?): ApiDisabledFlags =
        ApiDisabledFlags(
            maxTokensDisabled = config?.maxTokensDisabled ?: false,
            temperatureDisabled = config?.temperatureDisabled ?: false,
            topPDisabled = config?.topPDisabled ?: false,
            topKDisabled = config?.topKDisabled ?: false,
            minPDisabled = config?.minPDisabled ?: false,
            frequencyPenaltyDisabled = config?.frequencyPenaltyDisabled ?: false,
            presencePenaltyDisabled = config?.presencePenaltyDisabled ?: false,
        )

    fun apiOverrideName(
        config: ApiModelConfigurationEntity?,
        override: ChatModelOverride.Api,
    ): String =
        config
            ?.let {
                delegate.decryptStringOrNull(
                    it.displayName,
                    AadContext("ApiModelConfigurationEntity", "displayName", override.configId.value).toBytes(),
                )
            }?.takeIf { it.isNotBlank() }
            ?: override.displayName

    fun apiOverrideSystemPrompt(
        config: ApiModelConfigurationEntity?,
        override: ChatModelOverride.Api,
    ): String? =
        config?.systemPrompt?.let {
            delegate.decryptStringOrNull(
                it,
                AadContext("ApiModelConfigurationEntity", "systemPrompt", override.configId.value).toBytes(),
            )
        }

    fun apiOverrideReasoningEffort(config: ApiModelConfigurationEntity?): ApiReasoningEffort? =
        config?.reasoningEffort?.let { ApiReasoningEffort.fromWireValue(it) }

    fun apiOverridePricing(config: ApiModelConfigurationEntity?): ApiModelSavedPricing? =
        config?.let {
            ApiModelSavedPricing(
                promptUsdPerMillion = it.promptPriceUsdPerMillion,
                completionUsdPerMillion = it.completionPriceUsdPerMillion,
                cachedPromptUsdPerMillion = it.cachedPromptPriceUsdPerMillion,
            ).takeIf { p -> p.hasPromptAndCompletionRates() }
        }

    fun apiOverrideBaseUrl(credentials: ApiCredentialsEntity?): String? = credentials?.baseUrl ?: credentials?.provider?.defaultBaseUrl()

    suspend fun loadApiConfiguration(override: ChatModelOverride.Api): ActiveModelConfiguration? {
        val config = apiConfigsDao.getById(override.configId)
        val credentials = config?.let { apiCredentialsDao.getById(it.apiCredentialsId) }
        return buildApiConfiguration(
            id = override.configId,
            display =
                ActiveModelDisplayFields(
                    displayName = apiOverrideName(config = config, override = override),
                    modelId = config?.modelId ?: "",
                    systemPrompt = apiOverrideSystemPrompt(config = config, override = override),
                ),
            config = config,
            credentials = credentials,
        )
    }
}
