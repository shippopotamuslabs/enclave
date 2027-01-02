package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.ApiModelMapper
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing
import com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy
import com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort

internal class ApiModelRepositoryImplDomainDelegate(
    private val apiKeyManager: ApiKeyManager,
    private val healer: SensitivePersistenceSelfHealer,
) {
    fun toDomain(
        entity: ApiCredentialsEntity,
        readRepairs: MutableList<SensitiveRoomReadRepair>?,
    ): ApiCredentials {
        val e = SensitiveEntityFieldEncryptors.decrypt(entity, healer, readRepairs)
        return ApiCredentials(
            id = e.id,
            displayName = e.displayName,
            provider = e.provider,
            baseUrl = e.baseUrl,
            credentialAlias = e.credentialAlias,
            encryptedApiKey = e.encryptedApiKey,
            openaiApiMode = e.openaiApiMode,
        )
    }

    fun toDomain(
        entity: ApiModelConfigurationEntity,
        readRepairs: MutableList<SensitiveRoomReadRepair>?,
    ): ApiModelConfiguration {
        val e = SensitiveEntityFieldEncryptors.decrypt(entity, healer, readRepairs)
        return ApiModelConfiguration(
            id = e.id,
            apiCredentialsId = e.apiCredentialsId,
            modelId = e.modelId,
            isMultimodal = e.isMultimodal,
            displayName = e.displayName,
            maxTokens = e.maxTokens,
            contextWindow = e.contextWindow,
            temperature = e.temperature,
            topP = e.topP,
            topK = e.topK,
            minP = e.minP,
            frequencyPenalty = e.frequencyPenalty,
            presencePenalty = e.presencePenalty,
            systemPrompt = e.systemPrompt,
            reasoningEffort = ApiReasoningEffort.fromWireValue(e.reasoningEffort),
            maxTokensDisabled = e.maxTokensDisabled,
            temperatureDisabled = e.temperatureDisabled,
            topPDisabled = e.topPDisabled,
            topKDisabled = e.topKDisabled,
            minPDisabled = e.minPDisabled,
            frequencyPenaltyDisabled = e.frequencyPenaltyDisabled,
            presencePenaltyDisabled = e.presencePenaltyDisabled,
            customHeaders = ApiModelMapper.deserializeCustomHeaders(e.customHeaders),
            openRouterRouting =
                OpenRouterRoutingConfiguration(
                    providerSort = OpenRouterProviderSort.fromWireValue(e.openRouterProviderSort),
                    allowFallbacks = e.openRouterAllowFallbacks ?: true,
                    requireParameters = e.openRouterRequireParameters ?: false,
                    dataCollectionPolicy = OpenRouterDataCollectionPolicy.fromWireValue(e.openRouterDataCollectionPolicy),
                    zeroDataRetention = e.openRouterZeroDataRetention ?: false,
                    preferredProvider = e.openRouterPreferredProvider,
                ),
            includeReasoningContentOnRequest = e.includeReasoningContentOnRequest,
            pricing =
                ApiModelSavedPricing(
                    promptUsdPerMillion = e.promptPriceUsdPerMillion,
                    completionUsdPerMillion = e.completionPriceUsdPerMillion,
                    cachedPromptUsdPerMillion = e.cachedPromptPriceUsdPerMillion,
                ),
        )
    }

    fun resolveApiKey(
        apiKey: String,
        sourceCredentialAlias: String?,
        fallbackAlias: String?,
    ): String? {
        if (apiKey.isNotBlank()) {
            return apiKey
        }
        if (!sourceCredentialAlias.isNullOrBlank() && sourceCredentialAlias != fallbackAlias) {
            return requireNotNull(apiKeyManager.get(sourceCredentialAlias)) {
                "Stored API key not found for alias: $sourceCredentialAlias"
            }
        }
        if (!fallbackAlias.isNullOrBlank()) {
            return apiKeyManager.get(fallbackAlias)
        }
        return null
    }
}
