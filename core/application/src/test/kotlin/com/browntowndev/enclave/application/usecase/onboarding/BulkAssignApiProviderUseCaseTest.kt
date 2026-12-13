package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft
import com.browntowndev.enclave.application.usecase.usecase.FakeSaveApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.usecase.FakeSaveApiModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.usecase.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing
import com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy
import com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BulkAssignApiProviderUseCaseTest {
    private lateinit var fakeSaveCredentials: FakeSaveApiCredentialsUseCase
    private lateinit var fakeSaveConfig: FakeSaveApiModelConfigurationUseCase
    private lateinit var fakeSetDefault: FakeSetDefaultModelUseCase
    private lateinit var useCase: BulkAssignApiProviderUseCaseImpl

    @BeforeEach
    fun setUp() {
        fakeSaveCredentials = FakeSaveApiCredentialsUseCase()
        fakeSaveConfig = FakeSaveApiModelConfigurationUseCase()
        fakeSetDefault = FakeSetDefaultModelUseCase()

        useCase =
            BulkAssignApiProviderUseCaseImpl(
                saveApiCredentialsUseCase = fakeSaveCredentials,
                saveApiModelConfigurationUseCase = fakeSaveConfig,
                setDefaultModelUseCase = fakeSetDefault,
            )
    }

    @Test
    fun `invoke rejects fal provider for chat slots`() =
        runTest {
            val credentials =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "fal.ai",
                    provider = ApiProvider.FAL,
                    credentialAlias = "fal",
                )

            val result =
                useCase.invoke(
                    credentials = credentials,
                    apiKey = "fal-key",
                    presetDraft =
                        ApiPresetDraft(
                            modelId = "fal-ai/flux-pro",
                            displayName = "FAL",
                        ),
                    targetSlots = BulkAssignApiProviderUseCase.TEXT_SLOTS,
                )

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            assertTrue(result.exceptionOrNull()?.message?.contains("media-only") == true)
            assertEquals(0, fakeSetDefault.recordedCalls.size)
        }

    // -------- OB-14 --------

    @Test
    @DisplayName("OB-14 — BulkAssignApiProviderUseCase assigns all six TEXT_SLOTS")
    fun `OB-14 invoke assigns credentials to all six TEXT_SLOTS and returns credentialsId`() =
        runTest {
            fakeSaveCredentials.idToReturn = ApiCredentialsId("creds-abc")
            fakeSaveConfig.idToReturn = Result.success(ApiModelConfigurationId("config-xyz"))

            val credentials =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "OpenRouter",
                    provider = ApiProvider.OPENROUTER,
                    credentialAlias = "openrouter",
                )

            val result =
                useCase.invoke(
                    credentials = credentials,
                    apiKey = "sk-key-123",
                    presetDraft =
                        ApiPresetDraft(
                            modelId = "openrouter/gpt-4o",
                            displayName = "OpenRouter Preset",
                        ),
                    targetSlots = BulkAssignApiProviderUseCase.TEXT_SLOTS,
                )

            // Result must be success with the persisted credential id
            assertTrue(result.isSuccess)
            assertEquals(ApiCredentialsId("creds-abc"), result.getOrThrow())

            // SetDefaultModel must have been called exactly 6 times (one per TEXT_SLOT)
            assertEquals(6, fakeSetDefault.recordedCalls.size)

            // Every call must use the config-xyz id and null localConfigId
            val expectedSlots =
                listOf(
                    ModelType.MAIN,
                    ModelType.FAST,
                    ModelType.THINKING,
                    ModelType.DRAFT_ONE,
                    ModelType.DRAFT_TWO,
                    ModelType.FINAL_SYNTHESIS,
                )
            val recordedModelTypes = fakeSetDefault.recordedCalls.map { it.modelType }
            assertTrue(
                recordedModelTypes.containsAll(expectedSlots),
                "Expected all TEXT_SLOTS to be assigned, but got: $recordedModelTypes",
            )

            for (call in fakeSetDefault.recordedCalls) {
                assertEquals(
                    ApiModelConfigurationId("config-xyz"),
                    call.apiConfigId,
                    "Each recorded call must have apiConfigId = config-xyz, but call for ${call.modelType} had ${call.apiConfigId}",
                )
                assertNull(
                    call.localConfigId,
                    "Each recorded call must have localConfigId = null, but call for ${call.modelType} had ${call.localConfigId}",
                )
            }
        }

    @Test
    fun `invoke persists the full configuration fields and assigns TEXT_SLOTS`() =
        runTest {
            fakeSaveCredentials.idToReturn = ApiCredentialsId("creds-abc")
            fakeSaveConfig.idToReturn = Result.success(ApiModelConfigurationId("config-xyz"))

            val credentials =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "OpenRouter",
                    provider = ApiProvider.OPENROUTER,
                    credentialAlias = "openrouter",
                )
            val presetDraft =
                ApiPresetDraft(
                    id = ApiModelConfigurationId("stale-config-id"),
                    modelId = "openrouter/gpt-4o",
                    isMultimodal = true,
                    displayName = "GPT-4o tuned",
                    maxTokens = "8192",
                    contextWindow = "128000",
                    temperature = 0.2,
                    topP = 0.9,
                    topK = "20",
                    minP = 0.1,
                    frequencyPenalty = 0.3,
                    presencePenalty = 0.4,
                    systemPrompt = "You are terse.",
                    reasoningEffort = ApiReasoningEffort.HIGH,
                    maxTokensDisabled = true,
                    temperatureDisabled = true,
                    topPDisabled = false,
                    topKDisabled = true,
                    minPDisabled = false,
                    frequencyPenaltyDisabled = true,
                    presencePenaltyDisabled = false,
                    customHeaders = listOf("X-Trace" to "on", "X-Region" to "eu"),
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

            val result =
                useCase.invoke(
                    credentials = credentials,
                    apiKey = "sk-key-123",
                    presetDraft = presetDraft,
                    targetSlots = BulkAssignApiProviderUseCase.TEXT_SLOTS,
                )

            assertTrue(result.isSuccess)
            assertEquals(1, fakeSaveConfig.recordedConfigurations.size)
            // Every supplied draft field survives canonical conversion; only the
            // configuration id is cleared and the credentials id replaced with the persisted one.
            assertEquals(
                ApiModelConfiguration(
                    id = ApiModelConfigurationId(""),
                    apiCredentialsId = ApiCredentialsId("creds-abc"),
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
                ),
                fakeSaveConfig.recordedConfigurations.single(),
            )
            assertEquals(BulkAssignApiProviderUseCase.TEXT_SLOTS, fakeSetDefault.recordedCalls.map { it.modelType })
        }
}
