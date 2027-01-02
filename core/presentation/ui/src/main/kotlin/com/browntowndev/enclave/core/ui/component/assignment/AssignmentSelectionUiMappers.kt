package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
import com.browntowndev.enclave.domain.model.config.isByokVaultProxyEligible
import com.browntowndev.enclave.domain.model.inference.StoredProviderBaseUrlMigration
import javax.inject.Inject

/**
 * The presentation-side entry to the domain stored-URL migration policy
 * (ENC-788): returns [baseUrl] unchanged unless [provider] is a closed-set
 * provider whose stored URL needs migration.
 */
internal fun migratedBaseUrlFor(
    provider: ApiProviderUi,
    baseUrl: String?,
): String? = StoredProviderBaseUrlMigration.migrate(provider.toDomain(), baseUrl)

class ApiModelAssetUiMapper
    @Inject
    constructor() {
        fun map(asset: ApiModelAsset): ApiModelAssetUi =
            ApiModelAssetUi(
                credentialsId = asset.credentials.id.value,
                displayName = asset.credentials.displayName,
                provider = asset.credentials.provider.toAssignmentUi(),
                // Stored-URL migration lives here, in the mapping layer (ENC-788):
                // legacy provider URLs are migrated before any composable sees
                // them, and the provider default applies only when no stored
                // URL survives migration.
                baseUrl =
                    StoredProviderBaseUrlMigration.migrate(
                        provider = asset.credentials.provider,
                        baseUrl = asset.credentials.baseUrl,
                    ) ?: asset.credentials.provider.defaultBaseUrl(),
                credentialAlias = asset.credentials.credentialAlias,
                configurations = asset.configurations.map(::mapConfig),
                byokVaultCredentialId =
                    asset.credentials.byokVaultCredentialId.takeIf { asset.credentials.isByokVaultProxyEligible },
                openaiApiMode = asset.credentials.openaiApiMode?.toAssignmentUi() ?: OpenAiApiModeUi.RESPONSES,
            )

        fun mapReusable(asset: ApiModelAsset): ReusableApiCredentialUi =
            ReusableApiCredentialUi(
                credentialsId = asset.credentials.id.value,
                displayName = asset.credentials.displayName,
                providerLabel = asset.credentials.provider.displayName,
                credentialAlias = asset.credentials.credentialAlias,
            )

        fun mapConfig(config: ApiModelConfiguration): ApiModelConfigUi =
            ApiModelConfigUi(
                id = config.id.value,
                credentialsId = config.apiCredentialsId.value,
                modelId = config.modelId,
                isMultimodal = config.isMultimodal,
                displayName = config.displayName,
                maxTokens = config.maxTokens.toString(),
                contextWindow = config.contextWindow.toString(),
                temperature = config.temperature,
                topP = config.topP,
                topK = config.topK?.toString() ?: "40",
                minP = config.minP,
                frequencyPenalty = config.frequencyPenalty,
                presencePenalty = config.presencePenalty,
                maxTokensDisabled = config.maxTokensDisabled,
                temperatureDisabled = config.temperatureDisabled,
                topPDisabled = config.topPDisabled,
                topKDisabled = config.topKDisabled,
                minPDisabled = config.minPDisabled,
                frequencyPenaltyDisabled = config.frequencyPenaltyDisabled,
                presencePenaltyDisabled = config.presencePenaltyDisabled,
                customHeaders = config.customHeaders.map { CustomHeaderUi(it.key, it.value) },
                openRouterRouting = config.openRouterRouting.toAssignmentUi(),
                thinkingEnabled = false,
                systemPrompt = config.systemPrompt,
                reasoningEffort = config.reasoningEffort?.toAssignmentUi(),
                includeReasoningContentOnRequest = config.includeReasoningContentOnRequest,
                promptPriceUsdPerMillion =
                    config.pricing.promptUsdPerMillion
                        ?.let(ApiModelPricingFormat::formatUsdPerMillion)
                        .orEmpty(),
                completionPriceUsdPerMillion =
                    config.pricing.completionUsdPerMillion
                        ?.let(ApiModelPricingFormat::formatUsdPerMillion)
                        .orEmpty(),
                cachedPromptPriceUsdPerMillion =
                    config.pricing.cachedPromptUsdPerMillion
                        ?.let(ApiModelPricingFormat::formatUsdPerMillion)
                        .orEmpty(),
            )
    }
