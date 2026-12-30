package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.application.usecase.byok.EnrollByokVaultCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialOutcome
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft
import com.browntowndev.enclave.application.usecase.usecase.FakeObserveAccountPresenceUseCase
import com.browntowndev.enclave.application.usecase.usecase.FakeSaveApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.usecase.FakeSaveApiModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.usecase.FakeSaveByokCredentialUseCase
import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokVaultPort
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.domain.model.auth.AccountPresence
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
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
    private lateinit var fakeSaveByok: FakeSaveByokCredentialUseCase
    private lateinit var fakePresence: FakeObserveAccountPresenceUseCase
    private lateinit var fakeSaveConfig: FakeSaveApiModelConfigurationUseCase
    private lateinit var fakeSetDefault: FakeSetDefaultModelUseCase
    private lateinit var useCase: BulkAssignApiProviderUseCaseImpl

    @BeforeEach
    fun setUp() {
        fakeSaveByok = FakeSaveByokCredentialUseCase()
        fakePresence = FakeObserveAccountPresenceUseCase()
        fakeSaveConfig = FakeSaveApiModelConfigurationUseCase()
        fakeSetDefault = FakeSetDefaultModelUseCase()

        useCase =
            BulkAssignApiProviderUseCaseImpl(
                saveByokCredentialUseCase = fakeSaveByok,
                saveApiModelConfigurationUseCase = fakeSaveConfig,
                setDefaultModelUseCase = fakeSetDefault,
                observeAccountPresenceUseCase = fakePresence,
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
            assertEquals(0, fakeSetDefault.calls.size)
        }

    // -------- OB-14 --------

    @Test
    @DisplayName("OB-14 — BulkAssignApiProviderUseCase assigns all five TEXT_SLOTS")
    fun `OB-14 invoke assigns credentials to all five TEXT_SLOTS and returns credentialsId`() =
        runTest {
            fakeSaveByok.result = SaveByokCredentialOutcome.SavedLocally(ApiCredentialsId("creds-abc"))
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

            // SetDefaultModel must have been called exactly 5 times (one per TEXT_SLOT)
            assertEquals(5, fakeSetDefault.calls.size)

            // Every call must use the config-xyz id and null localConfigId
            val expectedSlots =
                listOf(
                    ModelType.MAIN,
                    ModelType.DEFAULT,
                    ModelType.DRAFT_ONE,
                    ModelType.DRAFT_TWO,
                    ModelType.FINAL_SYNTHESIS,
                )
            val recordedModelTypes = fakeSetDefault.calls.map { it.modelType }
            assertTrue(
                recordedModelTypes.containsAll(expectedSlots),
                "Expected all TEXT_SLOTS to be assigned, but got: $recordedModelTypes",
            )

            for (call in fakeSetDefault.calls) {
                assertEquals(
                    com.browntowndev.enclave.domain.model.config.DefaultModelTarget.Api(
                        ApiModelConfigurationId("config-xyz"),
                    ),
                    call.target,
                    "Each recorded call must have Api(config-xyz) target, but call for ${call.modelType} had ${call.target}",
                )
            }
        }

    @Test
    fun `invoke persists the full configuration fields and assigns TEXT_SLOTS`() =
        runTest {
            fakeSaveByok.result = SaveByokCredentialOutcome.SavedLocally(ApiCredentialsId("creds-abc"))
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
            assertEquals(BulkAssignApiProviderUseCase.TEXT_SLOTS, fakeSetDefault.calls.map { it.modelType })
        }

    // -------- ENC-1345: shared BYOK save routing --------

    private fun realWiredUseCase(
        repository: FakeApiModelPort,
        vaultPort: FakeByokVaultPort,
        fakeSaveCredentials: FakeSaveApiCredentialsUseCase,
    ): BulkAssignApiProviderUseCaseImpl =
        BulkAssignApiProviderUseCaseImpl(
            saveByokCredentialUseCase =
                SaveByokCredentialUseCaseImpl(
                    enrollByokVaultCredentialUseCase =
                        EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, FakeApiKeyProvider()),
                    saveApiCredentialsUseCase = fakeSaveCredentials,
                    apiModelRepository = repository,
                ),
            saveApiModelConfigurationUseCase = fakeSaveConfig,
            setDefaultModelUseCase = fakeSetDefault,
            observeAccountPresenceUseCase = fakePresence,
        )

    private fun openRouterCredentials() =
        ApiCredentials(
            id = ApiCredentialsId(""),
            displayName = "OpenRouter",
            provider = ApiProvider.OPENROUTER,
            credentialAlias = "openrouter",
        )

    private fun openRouterDraft() =
        ApiPresetDraft(modelId = "openrouter/gpt-4o", displayName = "OpenRouter Preset")

    @Test
    fun `signed-in typed key enrolls and assigns against the marker row`() =
        runTest {
            val repository = FakeApiModelPort()
            repository.saveCredentialsResultId = ApiCredentialsId("marker-row")
            val vaultPort = FakeByokVaultPort()
            val fakeSaveCredentials = FakeSaveApiCredentialsUseCase()
            fakePresence.presence = AccountPresence.SignedIn
            val wired = realWiredUseCase(repository, vaultPort, fakeSaveCredentials)

            val result =
                wired.invoke(
                    credentials = openRouterCredentials(),
                    apiKey = "sk-typed",
                    presetDraft = openRouterDraft(),
                    targetSlots = BulkAssignApiProviderUseCase.TEXT_SLOTS,
                )

            assertTrue(result.isSuccess)
            assertEquals(ApiCredentialsId("marker-row"), result.getOrThrow())
            assertEquals(1, vaultPort.enrollCalls.size)
            assertEquals("sk-typed", vaultPort.enrollCalls.single().third)
            assertTrue(fakeSaveCredentials.calls.isEmpty())
            val savedRow = repository.saveCredentialsCalls.single()
            assertEquals("", savedRow.apiKey)
            assertEquals(
                ByokVaultCredentialMarker.aliasFor("cred-1"),
                savedRow.credentials.credentialAlias,
            )
            assertEquals(
                ApiCredentialsId("marker-row"),
                fakeSaveConfig.recordedConfigurations.single().apiCredentialsId,
            )
            assertEquals(BulkAssignApiProviderUseCase.TEXT_SLOTS, fakeSetDefault.calls.map { it.modelType })
        }

    @Test
    fun `signed-out typed key fails blocked with zero saves`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val fakeSaveCredentials = FakeSaveApiCredentialsUseCase()
            fakePresence.presence = AccountPresence.NoAccount
            val wired = realWiredUseCase(repository, vaultPort, fakeSaveCredentials)

            val result =
                wired.invoke(
                    credentials = openRouterCredentials(),
                    apiKey = "sk-typed",
                    presetDraft = openRouterDraft(),
                )

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is InferenceModelNotConfiguredException)
            assertEquals(
                "Sign in to store your provider key in your vault.",
                result.exceptionOrNull()?.message,
            )
            assertTrue(vaultPort.enrollCalls.isEmpty())
            assertTrue(repository.saveCredentialsCalls.isEmpty())
            assertTrue(fakeSaveCredentials.calls.isEmpty())
            assertTrue(fakeSaveConfig.recordedConfigurations.isEmpty())
            assertTrue(fakeSetDefault.calls.isEmpty())
        }

    @Test
    fun `signed-in non-proxy provider typed key fails blocked with zero saves`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val fakeSaveCredentials = FakeSaveApiCredentialsUseCase()
            fakePresence.presence = AccountPresence.SignedIn
            val wired = realWiredUseCase(repository, vaultPort, fakeSaveCredentials)
            val credentials =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "Anthropic",
                    provider = ApiProvider.ANTHROPIC,
                    credentialAlias = "anthropic",
                )

            val result =
                wired.invoke(
                    credentials = credentials,
                    apiKey = "sk-ant",
                    presetDraft = ApiPresetDraft(modelId = "claude-sonnet", displayName = "Anthropic"),
                )

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is InferenceModelNotConfiguredException)
            assertEquals(
                "Anthropic cloud chat is not available through Enclave functions yet.",
                result.exceptionOrNull()?.message,
            )
            assertTrue(vaultPort.enrollCalls.isEmpty())
            assertTrue(repository.saveCredentialsCalls.isEmpty())
            assertTrue(fakeSaveCredentials.calls.isEmpty())
            assertTrue(fakeSaveConfig.recordedConfigurations.isEmpty())
            assertTrue(fakeSetDefault.calls.isEmpty())
        }

    @Test
    fun `blank key saves locally exactly as before`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val fakeSaveCredentials = FakeSaveApiCredentialsUseCase()
            fakeSaveCredentials.idToReturn = ApiCredentialsId("local-row")
            fakePresence.presence = AccountPresence.NoAccount
            val wired = realWiredUseCase(repository, vaultPort, fakeSaveCredentials)

            val result =
                wired.invoke(
                    credentials = openRouterCredentials(),
                    apiKey = "",
                    presetDraft = openRouterDraft(),
                )

            assertTrue(result.isSuccess)
            assertEquals(ApiCredentialsId("local-row"), result.getOrThrow())
            assertEquals(1, fakeSaveCredentials.calls.size)
            assertEquals("", fakeSaveCredentials.calls.single().apiKey)
            assertTrue(vaultPort.enrollCalls.isEmpty())
            assertEquals(
                ApiCredentialsId("local-row"),
                fakeSaveConfig.recordedConfigurations.single().apiCredentialsId,
            )
            assertEquals(5, fakeSetDefault.calls.size)
        }

    @Test
    fun `enroll failure fails with no preset or default writes`() =
        runTest {
            val repository = FakeApiModelPort()
            val vaultPort = FakeByokVaultPort()
            val failure = IllegalStateException("enroll boom")
            vaultPort.enrollFailure = failure
            val fakeSaveCredentials = FakeSaveApiCredentialsUseCase()
            fakePresence.presence = AccountPresence.SignedIn
            val wired = realWiredUseCase(repository, vaultPort, fakeSaveCredentials)

            val result =
                wired.invoke(
                    credentials = openRouterCredentials(),
                    apiKey = "sk-typed",
                    presetDraft = openRouterDraft(),
                )

            assertTrue(result.isFailure)
            assertEquals(failure, result.exceptionOrNull())
            assertTrue(repository.saveCredentialsCalls.isEmpty())
            assertTrue(fakeSaveConfig.recordedConfigurations.isEmpty())
            assertTrue(fakeSetDefault.calls.isEmpty())
        }
}
