package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing
import com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy
import com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ApiModelConfigUiToDomainTest {
    @Test
    fun `toDomain round-trips every persisted field of a full config`() {
        val domain =
            ApiModelConfiguration(
                id = ApiModelConfigurationId("config-1"),
                apiCredentialsId = ApiCredentialsId("creds-1"),
                modelId = "openrouter/gpt-4o",
                isMultimodal = true,
                displayName = "GPT-4o tuned",
                maxTokens = 8192,
                contextWindow = 128000,
                temperature = 0.2,
                topP = 0.9,
                topK = 20,
                minP = 0.1,
                frequencyPenalty = 0.3,
                presencePenalty = 0.4,
                systemPrompt = "You are terse.",
                reasoningEffort = ApiReasoningEffort.HIGH,
                maxTokensDisabled = true,
                temperatureDisabled = true,
                topKDisabled = true,
                frequencyPenaltyDisabled = true,
                customHeaders = mapOf("X-Trace" to "on", "X-Region" to "eu"),
                openRouterRouting =
                    OpenRouterRoutingConfiguration(
                        providerSort = OpenRouterProviderSort.PRICE,
                        allowFallbacks = false,
                        requireParameters = true,
                        dataCollectionPolicy = OpenRouterDataCollectionPolicy.ALLOW,
                        zeroDataRetention = true,
                        preferredProvider = "anthropic",
                    ),
                includeReasoningContentOnRequest = true,
                pricing =
                    ApiModelSavedPricing(
                        promptUsdPerMillion = 2.5,
                        completionUsdPerMillion = 10.0,
                        cachedPromptUsdPerMillion = 1.25,
                    ),
            )

        val ui = ApiModelAssetUiMapper().mapConfig(domain)

        assertEquals(domain, ui.toDomain())
    }

    @Test
    fun `toDomain falls back to domain defaults for unparseable numbers and drops blank headers`() {
        val ui =
            ApiModelConfigUi(
                modelId = "m",
                displayName = "M",
                maxTokens = "lots",
                contextWindow = "",
                topK = "many",
                customHeaders = listOf(CustomHeaderUi("X-Ok", "1"), CustomHeaderUi("", "orphan"), CustomHeaderUi("X-Blank", "")),
                promptPriceUsdPerMillion = "not-a-number",
            )

        val domain = ui.toDomain()

        assertEquals(4096, domain.maxTokens)
        assertEquals(4096, domain.contextWindow)
        assertEquals(40, domain.topK)
        assertEquals(mapOf("X-Ok" to "1"), domain.customHeaders)
        assertEquals(null, domain.pricing.promptUsdPerMillion)
    }

    @Test
    fun `toApiPresetDraft maps headers credentials and pricing strings`() {
        val ui =
            ApiModelConfigUi(
                id = "config-1",
                credentialsId = "creds-1",
                modelId = "m",
                displayName = "M",
                customHeaders = listOf(CustomHeaderUi("X-Trace", "on")),
                promptPriceUsdPerMillion = "2.5",
            )

        val draft = ui.toApiPresetDraft()

        assertEquals(ApiModelConfigurationId("config-1"), draft.id)
        assertEquals(ApiCredentialsId("creds-1"), draft.credentialsId)
        assertEquals(listOf("X-Trace" to "on"), draft.customHeaders)
        assertEquals(2.5, draft.pricing.promptUsdPerMillion)
    }
}
