package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiProviderDraftSaveResult
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherRule::class)
class ByokProvidersCoordinatorTest {
    private val apiProviderUseCases = FakeSettingsApiProviderUseCases()
    private val deletionHelper =
        SettingsDeletionHelper(FakeSettingsDeletionUseCases(), ReassignmentOptionUiMapper(), FakeViewModelErrorHandler())
    private val errorHandler = FakeViewModelErrorHandler()
    private val loggingPort =
        com.browntowndev.enclave.core.testing
            .FakeLoggingPort()
    private val telemetryEventPort = com.browntowndev.enclave.core.testing.FakeTelemetryEventPort()

    private lateinit var coordinator: ByokProvidersCoordinator

    @BeforeEach
    fun setup() {
        coordinator =
            ByokProvidersCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                deletionHelper = deletionHelper,
                apiModelAssetUiMapper = ApiModelAssetUiMapper(),
                errorHandler = errorHandler,
                loggingPort = loggingPort,
                emitOperationOutcomeUseCase =
                    com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase(telemetryEventPort),
                clock = com.browntowndev.enclave.domain.util.SystemClock(),
            )
    }

    @Test
    fun `onShowByokSheet updates sheet visibility`() =
        runTest {
            val apiState = MutableStateFlow(ApiProvidersTransientState())

            coordinator.onShowByokSheet(apiState, show = true)

            assertTrue(apiState.value.isSheetOpen)
        }

    @Test
    fun `onSelectApiProviderAsset clears key and resets preset`() =
        runTest {
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        presetDraft = ApiModelConfigUi(credentialsId = "existing"),
                    ),
                )
            val currentApiKey = MutableStateFlow("secret")
            val asset =
                ApiModelAssetUi(
                    credentialsId = "cred",
                    displayName = "OpenAI",
                    provider = ApiProvider.OPENAI.toAssignmentUi(),
                    baseUrl = null,
                    credentialAlias = "alias",
                    configurations = emptyList(),
                )

            coordinator.onSelectApiProviderAsset(this, apiState, currentApiKey, asset)

            assertEquals(asset, apiState.value.selectedAsset)
            assertEquals(asset, apiState.value.assetDraft)
            assertNull(apiState.value.presetDraft)
            assertEquals("", currentApiKey.value)
        }

    @Test
    fun `onApiModelConfigFieldChange updates preset draft`() =
        runTest {
            val apiState = MutableStateFlow(ApiProvidersTransientState())
            val config =
                ApiModelConfigUi(
                    credentialsId = "cred",
                    displayName = "Preset",
                )

            coordinator.onApiModelConfigFieldChange(apiState, config)

            assertEquals(config, apiState.value.presetDraft)
        }

    @Test
    fun `onSaveApiCredentials persists draft clears key and updates selection`() =
        runTest {
            val saveDraft = apiProviderUseCases.saveApiProviderDraft
            val persistedAsset =
                ApiModelAsset(
                    credentials =
                        ApiCredentials(
                            id = ApiCredentialsId("saved-cred"),
                            displayName = "OpenAI",
                            provider = ApiProvider.OPENAI,
                            credentialAlias = "openai-alias",
                        ),
                    configurations = emptyList(),
                )
            saveDraft.result = Result.success(ApiProviderDraftSaveResult(persistedAsset = persistedAsset))
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft =
                            ApiModelAssetUi(
                                credentialsId = "",
                                displayName = "OpenAI",
                                provider = ApiProvider.OPENAI.toAssignmentUi(),
                                baseUrl = null,
                                credentialAlias = "openai-alias",
                                configurations = emptyList(),
                            ),
                    ),
                )
            val currentApiKey = MutableStateFlow("sk-test")
            var successAsset: ApiModelAssetUi? = null

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = currentApiKey,
                onSuccess = { asset, _ -> successAsset = asset },
                onShowSnackbar = {},
            )
            advanceUntilIdle()

            assertEquals(1, saveDraft.calls.size)
            assertEquals("sk-test", saveDraft.calls.single().apiKey)
            assertEquals("", currentApiKey.value)
            assertEquals("saved-cred", apiState.value.selectedAsset?.credentialsId)
            assertEquals("OpenAI", apiState.value.assetDraft?.displayName)
            assertEquals("saved-cred", successAsset?.credentialsId)
        }

    @Test
    fun `onStartCreateApiModelAsset seeds empty draft`() =
        runTest {
            val apiState = MutableStateFlow(ApiProvidersTransientState(isSheetOpen = true))

            coordinator.onStartCreateApiModelAsset(apiState)

            assertNull(apiState.value.selectedAsset)
            assertEquals(ApiProvider.OPENAI.toAssignmentUi(), apiState.value.assetDraft?.provider)
            assertFalse(apiState.value.isDiscoveringApiModels)
        }

    @Test
    fun `onSaveApiModelConfig forwards parameter exclusions to saveApiPreset`() =
        runTest {
            val saveApiPreset = apiProviderUseCases.saveApiPreset
            saveApiPreset.result = Result.success(ApiModelConfigurationId("preset-1"))

            val credentialsId = ApiCredentialsId("cred-1")
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft =
                            ApiModelAssetUi(
                                credentialsId = credentialsId.value,
                                displayName = "OpenAI",
                                provider = ApiProvider.OPENAI.toAssignmentUi(),
                                baseUrl = null,
                                credentialAlias = "openai",
                                configurations = emptyList(),
                            ),
                        presetDraft =
                            ApiModelConfigUi(
                                credentialsId = credentialsId.value,
                                modelId = "o3-mini",
                                displayName = "Reasoning",
                                maxTokensDisabled = true,
                                temperatureDisabled = true,
                                topPDisabled = true,
                                topKDisabled = false,
                                minPDisabled = false,
                                frequencyPenaltyDisabled = true,
                                presencePenaltyDisabled = false,
                            ),
                    ),
                )

            coordinator.onSaveApiModelConfig(
                scope = this,
                apiState = apiState,
                onSuccess = {},
            )
            advanceUntilIdle()

            assertEquals(1, saveApiPreset.calls.size)
            assertEquals(
                true,
                saveApiPreset.calls
                    .single()
                    .draft.maxTokensDisabled,
            )
            assertEquals(
                true,
                saveApiPreset.calls
                    .single()
                    .draft.temperatureDisabled,
            )
            assertEquals(
                true,
                saveApiPreset.calls
                    .single()
                    .draft.topPDisabled,
            )
            assertEquals(
                false,
                saveApiPreset.calls
                    .single()
                    .draft.topKDisabled,
            )
            assertEquals(
                false,
                saveApiPreset.calls
                    .single()
                    .draft.minPDisabled,
            )
            assertEquals(
                true,
                saveApiPreset.calls
                    .single()
                    .draft.frequencyPenaltyDisabled,
            )
            assertEquals(
                false,
                saveApiPreset.calls
                    .single()
                    .draft.presencePenaltyDisabled,
            )
        }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-UI-STATE-001")
    fun scnUiState001_onShowOpenRouterProvidersSheetUpdatesUiStateOnSuccess() =
        runTest {
            val fetchUseCase = apiProviderUseCases.fetchOpenRouterModelEndpoints

            val mockEndpoints =
                listOf(
                    com.browntowndev.enclave.domain.model.config.OpenRouterModelEndpoint(
                        providerName = "Together",
                        providerSlug = "together",
                        contextLength = 131072,
                        promptPriceUsdPerMillion = 0.7,
                        completionPriceUsdPerMillion = 0.9,
                        quantization = "fp8",
                        isOperational = true,
                        uptime1d = 99.95,
                        latency30m = 0.25,
                        throughput30m = 45.0,
                    ),
                )

            fetchUseCase.result = mockEndpoints

            val apiState = MutableStateFlow(ApiProvidersTransientState())

            coordinator.onShowOpenRouterProvidersSheet(
                scope = this,
                apiState = apiState,
                show = true,
                modelId = "meta-llama/llama-3.3-70b-instruct",
                currentApiKey = "sk-or-key",
                credentialAlias = "alias",
                baseUrl = "https://openrouter.ai",
            )

            assertTrue(apiState.value.isOpenRouterProvidersSheetOpen)
            assertTrue(apiState.value.isLoadingEndpoints)
            assertFalse(apiState.value.endpointFetchError)

            advanceUntilIdle()

            assertFalse(apiState.value.isLoadingEndpoints)
            assertEquals(mockEndpoints, apiState.value.openRouterEndpoints)
            assertFalse(apiState.value.endpointFetchError)

            val outcomes = telemetryEventPort.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            val outcome = outcomes.single()
            assertEquals("settings.provider.openrouter.endpoints", outcome.operationName)
            assertEquals(
                com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind.SUCCESS,
                outcome.outcome,
            )
            assertEquals(null, outcome.failureClass)
            assertEquals(null, outcome.errorType)
        }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-ERROR-001")
    fun scnError001_onShowOpenRouterProvidersSheetEmitsErrorOnFailure() =
        runTest {
            val fetchUseCase = apiProviderUseCases.fetchOpenRouterModelEndpoints

            fetchUseCase.failure = java.io.IOException("HTTP 500")

            val apiState = MutableStateFlow(ApiProvidersTransientState())
            var snackbarMessage: String? = null

            coordinator.onShowOpenRouterProvidersSheet(
                scope = this,
                apiState = apiState,
                show = true,
                modelId = "meta-llama/llama-3.3-70b-instruct",
                currentApiKey = "sk-or-key",
                credentialAlias = "alias",
                baseUrl = "https://openrouter.ai",
                onShowSnackbar = { msg -> snackbarMessage = msg },
            )

            advanceUntilIdle()

            assertFalse(apiState.value.isLoadingEndpoints)
            assertTrue(apiState.value.endpointFetchError)
            assertEquals("Failed to fetch providers", snackbarMessage)
            assertEquals(1, loggingPort.errorCalls.size)
            assertEquals("ByokProvidersCoordinator", loggingPort.errorCalls.single().tag)
            assertEquals("Failed to fetch OpenRouter model endpoints", loggingPort.errorCalls.single().message)
            assertTrue(loggingPort.errorCalls.single().throwable is java.io.IOException)

            val outcomes = telemetryEventPort.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            val outcome = outcomes.single()
            assertEquals("settings.provider.openrouter.endpoints", outcome.operationName)
            assertEquals(
                com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind.FAILURE,
                outcome.outcome,
            )
            assertEquals(
                com.browntowndev.enclave.domain.model.telemetry.FailureClassification.EXPECTED,
                outcome.failureClass,
            )
            assertEquals(
                com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.UNKNOWN,
                outcome.errorType,
            )
            assertEquals("openrouter_endpoints_failed", outcome.errorMessage)
        }

    @Test
    fun `onShowOpenRouterProvidersSheet with blank modelId does not fetch or open sheet`() =
        runTest {
            val fetchUseCase = apiProviderUseCases.fetchOpenRouterModelEndpoints

            val apiState = MutableStateFlow(ApiProvidersTransientState())
            var snackbarMessage: String? = null

            coordinator.onShowOpenRouterProvidersSheet(
                scope = this,
                apiState = apiState,
                show = true,
                modelId = "",
                currentApiKey = "sk-or-key",
                credentialAlias = "alias",
                baseUrl = "https://openrouter.ai",
                onShowSnackbar = { msg -> snackbarMessage = msg },
            )

            advanceUntilIdle()

            assertFalse(apiState.value.isOpenRouterProvidersSheetOpen)
            assertFalse(apiState.value.isLoadingEndpoints)
            assertFalse(apiState.value.endpointFetchError)
            assertNull(snackbarMessage)
            assertTrue(fetchUseCase.calls.isEmpty())
        }
}
