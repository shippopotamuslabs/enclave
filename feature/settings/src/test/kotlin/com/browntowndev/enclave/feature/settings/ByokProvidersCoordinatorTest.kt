package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryScope
import com.browntowndev.enclave.application.usecase.settings.ApiProviderDraftSaveResult
import com.browntowndev.enclave.application.usecase.settings.ModelDeletionTarget
import com.browntowndev.enclave.application.usecase.settings.PreparedModelDeletion
import com.browntowndev.enclave.core.testing.FakeCrashBoundary
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandlerImpl
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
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
    private val deletionUseCases = FakeSettingsDeletionUseCases()
    private val deletionHelper =
        SettingsDeletionHelper(deletionUseCases, ReassignmentOptionUiMapper(), FakeViewModelErrorHandler())
    private val errorHandler = FakeViewModelErrorHandler()
    private val loggingPort =
        com.browntowndev.enclave.core.testing
            .FakeLoggingPort()
    private val telemetry =
        com.browntowndev.enclave.core.testing
            .FakeTelemetry()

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
                operationOutcomeEmitter = OperationOutcomeEmitter(telemetry = telemetry, clock = SystemClock(), loggingPort = FakeLoggingPort()),
                clock =
                    com.browntowndev.enclave.domain.util
                        .SystemClock(),
                enrollByokVaultCredentialUseCase = FakeEnrollByokVaultCredentialUseCase(),
                deleteByokVaultCredentialUseCase = FakeDeleteByokVaultCredentialUseCase(),
            )
    }

    private fun asset(
        credentialsId: String = "cred-1",
        provider: ApiProvider = ApiProvider.OPENAI,
        baseUrl: String? = null,
        credentialAlias: String = "alias-1",
    ) = ApiModelAssetUi(
        credentialsId = credentialsId,
        displayName = "Asset",
        provider = provider.toAssignmentUi(),
        baseUrl = baseUrl,
        credentialAlias = credentialAlias,
        configurations = emptyList(),
    )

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
                        presetDraft = ApiModelConfigUi(credentialsId = "existing", modelId = "gpt-4o"),
                        selectedReusableApiCredentialAlias = "reuse",
                        selectedReusableApiCredentialName = "Reuse",
                        discoveredApiModels = listOf(DiscoveredApiModel(id = "stale")),
                        connectionTestStatus = ApiConnectionTestStatus.SUCCESS,
                        connectionTestFingerprint = "fp",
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
            advanceUntilIdle()

            assertEquals(asset, apiState.value.selectedAsset)
            assertEquals(asset, apiState.value.assetDraft)
            assertNull(apiState.value.presetDraft)
            assertNull(apiState.value.selectedReusableApiCredentialAlias)
            assertNull(apiState.value.selectedReusableApiCredentialName)
            assertEquals(listOf("gpt-4o"), apiState.value.discoveredApiModels.map { it.id })
            assertEquals(ApiConnectionTestStatus.IDLE, apiState.value.connectionTestStatus)
            assertNull(apiState.value.connectionTestFingerprint)
            assertEquals("", currentApiKey.value)
            // Preset is nulled by select, so the re-entry fetch never fires.
            assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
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
    fun `onSaveApiCredentials blank-key edit persists draft and updates selection`() =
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
            val currentApiKey = MutableStateFlow("")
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
            assertEquals("", saveDraft.calls.single().apiKey)
            assertEquals("", currentApiKey.value)
            assertEquals("saved-cred", apiState.value.selectedAsset?.credentialsId)
            assertEquals("OpenAI", apiState.value.assetDraft?.displayName)
            assertEquals("saved-cred", successAsset?.credentialsId)
        }

    @Test
    fun `onSaveApiCredentials save throw records bounded error context (ENC-1184)`() =
        runTest {
            apiProviderUseCases.saveApiProviderDraft.result = Result.failure(IllegalStateException("save boom"))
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

            coordinator.onSaveApiCredentials(
                scope = CoroutineScope(coroutineContext + SupervisorJob()),
                apiState = apiState,
                currentApiKey = MutableStateFlow(""),
                onSuccess = { _, _ -> },
                onShowSnackbar = {},
            )
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("settings.providers.api.credentials.save", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("Failed to save API credentials", request.devMessage)
        }

    @Test
    fun `connection test throw records discovery error type (ENC-1184)`() =
        runTest {
            apiProviderUseCases.testApiProviderConnection.throwFailure = ProvidedInferenceException.Unauthenticated()
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = asset()))

            coordinator.onTestApiProviderConnection(
                scope = CoroutineScope(coroutineContext + SupervisorJob()),
                apiState = apiState,
                currentApiKey = MutableStateFlow("test-key"),
                onShowSnackbar = {},
            )
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("settings.providers.api.connection.test", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, request.errorType)
            assertEquals("Failed to test API provider connection", request.devMessage)
        }

    @Test
    fun `connection test Result failure emits exactly one expected outcome and no handler record (ENC-1185)`() =
        runTest {
            apiProviderUseCases.testApiProviderConnection.failure = ProvidedInferenceException.Unauthenticated()
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = asset()))
            var snackbar: String? = null

            coordinator.onTestApiProviderConnection(
                scope = CoroutineScope(coroutineContext + SupervisorJob()),
                apiState = apiState,
                currentApiKey = MutableStateFlow("test-key"),
                onShowSnackbar = { snackbar = it },
            )
            advanceUntilIdle()

            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("settings.providers.api.connection.test", outcome.operationName.value)
            assertEquals(com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
            // No-double-emit pairing: the throw path above records via the
            // handler; the Result path records only here.
            assertTrue(errorHandler.handledRequests.isEmpty())
            assertEquals(ApiConnectionTestStatus.IDLE, apiState.value.connectionTestStatus)
            assertTrue(snackbar != null)
        }

    @Test
    fun `onStartCreateApiModelAsset seeds empty draft`() =
        runTest {
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        isSheetOpen = true,
                        selectedAsset = asset(),
                        assetDraft = asset(),
                        presetDraft = ApiModelConfigUi(modelId = "gpt-4o"),
                        discoveredApiModels = listOf(DiscoveredApiModel(id = "gpt-4o")),
                        discoveredApiModelScope = ApiModelDiscoveryScope(ApiProvider.OPENAI, "", null),
                        connectionTestStatus = ApiConnectionTestStatus.SUCCESS,
                        connectionTestFingerprint = "fp",
                    ),
                )

            coordinator.onStartCreateApiModelAsset(apiState)

            assertNull(apiState.value.selectedAsset)
            assertEquals("", apiState.value.assetDraft?.credentialsId)
            assertEquals(ApiProvider.OPENAI.toAssignmentUi(), apiState.value.assetDraft?.provider)
            assertTrue(apiState.value.discoveredApiModels.isEmpty())
            assertNull(apiState.value.discoveredApiModelScope)
            assertNull(apiState.value.presetDraft)
            assertEquals(ApiConnectionTestStatus.IDLE, apiState.value.connectionTestStatus)
            assertNull(apiState.value.connectionTestFingerprint)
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
            // The endpoints leg was deleted; the sheet
            // opens on the empty state and still emits the success outcome.
            val apiState = MutableStateFlow(ApiProvidersTransientState())

            coordinator.onShowOpenRouterProvidersSheet(
                scope = this,
                apiState = apiState,
                show = true,
                modelId = "meta-llama/llama-3.3-70b-instruct",
            )

            assertTrue(apiState.value.isOpenRouterProvidersSheetOpen)
            assertTrue(apiState.value.isLoadingEndpoints)
            assertFalse(apiState.value.endpointFetchError)

            advanceUntilIdle()

            assertFalse(apiState.value.isLoadingEndpoints)
            assertTrue(apiState.value.openRouterEndpoints.isEmpty())
            assertFalse(apiState.value.endpointFetchError)

            val outcomes = telemetry.emittedEvents.filterIsInstance<OperationOutcome>()
            assertEquals(1, outcomes.size)
            val outcome = outcomes.single()
            assertEquals("settings.provider.openrouter.endpoints", outcome.operationName.value)
            assertEquals(
                com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind.SUCCESS,
                outcome.outcome,
            )
            assertEquals(null, outcome.effectiveFailureClass)
            assertEquals(null, outcome.errorType)
        }

    @Test
    fun `onShowOpenRouterProvidersSheet with blank modelId does not fetch or open sheet`() =
        runTest {
            val apiState = MutableStateFlow(ApiProvidersTransientState())

            coordinator.onShowOpenRouterProvidersSheet(
                scope = this,
                apiState = apiState,
                show = true,
                modelId = "",
            )

            advanceUntilIdle()

            assertFalse(apiState.value.isOpenRouterProvidersSheetOpen)
            assertFalse(apiState.value.isLoadingEndpoints)
            assertFalse(apiState.value.endpointFetchError)
        }

    @Test
    fun `onFetchApiModels without preset draft is a no-op`() =
        runTest {
            val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = asset()))

            coordinator.onFetchApiModels(this, apiState, MutableStateFlow("sk-test"))
            advanceUntilIdle()

            assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
            assertFalse(apiState.value.isDiscoveringApiModels)
        }

    @Test
    fun `onFetchApiModels passes preset model and reusable alias filters chat models and applies scope`() =
        runTest {
            val scope = ApiModelDiscoveryScope(ApiProvider.OPENAI, "https://api.openai.com", "reuse")
            apiProviderUseCases.discoverApiModels.result =
                ApiModelDiscoveryResult(
                    models =
                        listOf(
                            DiscoveredApiModel(id = "gpt-4o", isChatCapable = true),
                            DiscoveredApiModel(id = "dall-e-3", isChatCapable = false),
                        ),
                    scope = scope,
                    isTruncated = true,
                )
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = asset(baseUrl = "https://api.openai.com", credentialAlias = "draft-alias"),
                        presetDraft = ApiModelConfigUi(credentialsId = "cred-1", modelId = "gpt-4o"),
                        selectedReusableApiCredentialAlias = "reuse",
                    ),
                )

            coordinator.onFetchApiModels(this, apiState, MutableStateFlow(""))
            advanceUntilIdle()

            assertEquals(
                ApiModelDiscoveryRequest(
                    provider = ApiProvider.OPENAI,
                    currentApiKey = "",
                    credentialAlias = "reuse",
                    baseUrl = "https://api.openai.com",
                    selectedModelId = "gpt-4o",
                ),
                apiProviderUseCases.discoverApiModels.calls.single(),
            )
            assertEquals(listOf("gpt-4o"), apiState.value.discoveredApiModels.map { it.id })
            assertEquals(scope, apiState.value.discoveredApiModelScope)
            assertTrue(apiState.value.isDiscoveryTruncated)
            assertFalse(apiState.value.isDiscoveringApiModels)
        }

    @Test
    fun `onFetchApiModels failure emits bounded expected outcome with provider code`() =
        runTest {
            apiProviderUseCases.discoverApiModels.failure =
                ApiModelCatalogException(ApiModelCatalogErrorCode.UPSTREAM_SERVER_ERROR, "x")
            val appScope = TestScope()
            val realCoordinator =
                ByokProvidersCoordinator(
                    apiProviderUseCases = apiProviderUseCases,
                    deletionHelper = deletionHelper,
                    apiModelAssetUiMapper = ApiModelAssetUiMapper(),
                    errorHandler =
                        ViewModelErrorHandlerImpl(
                            loggingPort = FakeLoggingPort(),
                            crashBoundary = FakeCrashBoundary(),
                            clock = SystemClock(),
                            operationOutcomeEmitter = OperationOutcomeEmitter(telemetry = telemetry, clock = SystemClock(), loggingPort = FakeLoggingPort()),
                            applicationScope = appScope,
                        ),
                    loggingPort = loggingPort,
                    operationOutcomeEmitter =
                        OperationOutcomeEmitter(telemetry = telemetry, clock = SystemClock(), loggingPort = FakeLoggingPort()),
                    clock = SystemClock(),
                    enrollByokVaultCredentialUseCase = FakeEnrollByokVaultCredentialUseCase(),
                    deleteByokVaultCredentialUseCase = FakeDeleteByokVaultCredentialUseCase(),
                )
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = asset(),
                        presetDraft = ApiModelConfigUi(credentialsId = "cred-1", modelId = "gpt-4o"),
                    ),
                )

            realCoordinator.onFetchApiModels(this, apiState, MutableStateFlow("sk-test"))
            advanceUntilIdle()
            appScope.advanceUntilIdle()

            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("settings.providers.api.models.fetch", outcome.operationName.value)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)
            assertFalse(apiState.value.isDiscoveringApiModels)
        }

    @Test
    fun `onFetchApiModels unauthenticated catalog failure emits auth outcome with provider code`() =
        runTest {
            apiProviderUseCases.discoverApiModels.failure =
                ApiModelCatalogException(ApiModelCatalogErrorCode.UNAUTHENTICATED, "x")
            val appScope = TestScope()
            val realCoordinator =
                ByokProvidersCoordinator(
                    apiProviderUseCases = apiProviderUseCases,
                    deletionHelper = deletionHelper,
                    apiModelAssetUiMapper = ApiModelAssetUiMapper(),
                    errorHandler =
                        ViewModelErrorHandlerImpl(
                            loggingPort = FakeLoggingPort(),
                            crashBoundary = FakeCrashBoundary(),
                            clock = SystemClock(),
                            operationOutcomeEmitter = OperationOutcomeEmitter(telemetry = telemetry, clock = SystemClock(), loggingPort = FakeLoggingPort()),
                            applicationScope = appScope,
                        ),
                    loggingPort = loggingPort,
                    operationOutcomeEmitter =
                        OperationOutcomeEmitter(telemetry = telemetry, clock = SystemClock(), loggingPort = FakeLoggingPort()),
                    clock = SystemClock(),
                    enrollByokVaultCredentialUseCase = FakeEnrollByokVaultCredentialUseCase(),
                    deleteByokVaultCredentialUseCase = FakeDeleteByokVaultCredentialUseCase(),
                )
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = asset(),
                        presetDraft = ApiModelConfigUi(credentialsId = "cred-1", modelId = "gpt-4o"),
                    ),
                )

            realCoordinator.onFetchApiModels(this, apiState, MutableStateFlow("sk-test"))
            advanceUntilIdle()
            appScope.advanceUntilIdle()

            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("settings.providers.api.models.fetch", outcome.operationName.value)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
            assertFalse(apiState.value.isDiscoveringApiModels)
        }

    private suspend fun TestScope.fetchWithFailure(
        cause: Throwable,
    ): Pair<OperationOutcome, MutableStateFlow<ApiProvidersTransientState>> {
        apiProviderUseCases.discoverApiModels.failure = cause
        val appScope = TestScope()
        val realCoordinator =
            ByokProvidersCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                deletionHelper = deletionHelper,
                apiModelAssetUiMapper = ApiModelAssetUiMapper(),
                errorHandler =
                    ViewModelErrorHandlerImpl(
                        loggingPort = FakeLoggingPort(),
                        crashBoundary = FakeCrashBoundary(),
                        clock = SystemClock(),
                        operationOutcomeEmitter = OperationOutcomeEmitter(telemetry = telemetry, clock = SystemClock(), loggingPort = FakeLoggingPort()),
                        applicationScope = appScope,
                    ),
                loggingPort = loggingPort,
                operationOutcomeEmitter =
                    OperationOutcomeEmitter(telemetry = telemetry, clock = SystemClock(), loggingPort = FakeLoggingPort()),
                clock = SystemClock(),
                enrollByokVaultCredentialUseCase = FakeEnrollByokVaultCredentialUseCase(),
                deleteByokVaultCredentialUseCase = FakeDeleteByokVaultCredentialUseCase(),
            )
        val apiState =
            MutableStateFlow(
                ApiProvidersTransientState(
                    assetDraft = asset(),
                    presetDraft = ApiModelConfigUi(credentialsId = "cred-1", modelId = "gpt-4o"),
                ),
            )

        realCoordinator.onFetchApiModels(this, apiState, MutableStateFlow("sk-test"))
        advanceUntilIdle()
        appScope.advanceUntilIdle()
        return telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single() to apiState
    }

    @Test
    fun `onFetchApiModels blank credential illegal argument emits validation outcome`() =
        runTest {
            val (outcome, apiState) = fetchWithFailure(IllegalArgumentException("blank credential"))

            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
            assertFalse(apiState.value.isDiscoveringApiModels)
        }

    @Test
    fun `onFetchApiModels stream ended emits offline outcome`() =
        runTest {
            val (outcome, apiState) = fetchWithFailure(ProvidedInferenceException.StreamEndedUnexpectedly())

            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.NETWORK_OFFLINE, outcome.errorType)
            assertFalse(apiState.value.isDiscoveringApiModels)
        }

    @Test
    fun `onFetchApiModels not entitled catalog failure emits auth entitled outcome`() =
        runTest {
            val (outcome, apiState) =
                fetchWithFailure(ApiModelCatalogException(ApiModelCatalogErrorCode.NOT_ENTITLED, "x"))

            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.AUTH_NOT_ENTITLED, outcome.errorType)
            assertFalse(apiState.value.isDiscoveringApiModels)
        }

    @Test
    fun `onFetchApiModels cancellation emits no outcome and clears discovering`() =
        runTest {
            apiProviderUseCases.discoverApiModels.failure = CancellationException("cancelled")
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = asset(),
                        presetDraft = ApiModelConfigUi(credentialsId = "cred-1", modelId = "gpt-4o"),
                    ),
                )

            coordinator.onFetchApiModels(this, apiState, MutableStateFlow("sk-test"))
            advanceUntilIdle()

            assertTrue(errorHandler.handledRequests.isEmpty())
            assertFalse(apiState.value.isDiscoveringApiModels)
        }

    @Test
    fun `onFetchApiModels with blank key and no credential alias is a no-op`() =
        runTest {
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = asset(credentialAlias = ""),
                        presetDraft = ApiModelConfigUi(credentialsId = "cred-1", modelId = "gpt-4o"),
                    ),
                )

            coordinator.onFetchApiModels(this, apiState, MutableStateFlow("  "))
            advanceUntilIdle()

            assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
            assertFalse(apiState.value.isDiscoveringApiModels)
        }

    @Test
    fun `onApiProviderAssetDraftChange scope change clears discovery and reusable credential without fetching`() =
        runTest {
            val preset = ApiModelConfigUi(credentialsId = "cred-1", modelId = "claude-sonnet")
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = asset(),
                        presetDraft = preset,
                        selectedReusableApiCredentialAlias = "reuse",
                        selectedReusableApiCredentialName = "Reuse",
                        discoveredApiModels = listOf(DiscoveredApiModel(id = "stale")),
                        discoveredApiModelScope = ApiModelDiscoveryScope(ApiProvider.OPENAI, "", null),
                    ),
                )

            coordinator.onApiProviderAssetDraftChange(
                this,
                apiState,
                MutableStateFlow(""),
                asset(provider = ApiProvider.ANTHROPIC),
            )
            advanceUntilIdle()

            assertEquals(ApiProvider.ANTHROPIC.toAssignmentUi(), apiState.value.assetDraft?.provider)
            assertNull(apiState.value.selectedReusableApiCredentialAlias)
            assertNull(apiState.value.selectedReusableApiCredentialName)
            assertEquals(listOf("claude-sonnet"), apiState.value.discoveredApiModels.map { it.id })
            assertNull(apiState.value.discoveredApiModelScope)
            assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
        }

    @Test
    fun `onApiProviderAssetDraftChange same scope keeps discovery and invalidates stale connection success`() =
        runTest {
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = asset(baseUrl = "https://api.openai.com"),
                        discoveredApiModels = listOf(DiscoveredApiModel(id = "gpt-4o")),
                        discoveredApiModelScope =
                            ApiModelDiscoveryScope(ApiProvider.OPENAI, "https://api.openai.com", "alias-1"),
                        connectionTestStatus = ApiConnectionTestStatus.SUCCESS,
                        connectionTestFingerprint = "some-other-fingerprint",
                    ),
                )

            coordinator.onApiProviderAssetDraftChange(
                this,
                apiState,
                MutableStateFlow("sk-test"),
                asset(baseUrl = "https://api.openai.com "),
            )
            advanceUntilIdle()

            assertEquals(listOf("gpt-4o"), apiState.value.discoveredApiModels.map { it.id })
            assertEquals(
                ApiModelDiscoveryScope(ApiProvider.OPENAI, "https://api.openai.com", "alias-1"),
                apiState.value.discoveredApiModelScope,
            )
            assertEquals(ApiConnectionTestStatus.IDLE, apiState.value.connectionTestStatus)
            assertNull(apiState.value.connectionTestFingerprint)
            assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
        }

    @Test
    fun `onSaveApiCredentials shares vaulted reusable alias when key blank and does not reset state`() =
        runTest {
            val persisted =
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
            val createdPreset =
                ApiModelConfiguration(
                    id = ApiModelConfigurationId("preset-1"),
                    apiCredentialsId = ApiCredentialsId("saved-cred"),
                    modelId = "gpt-4o",
                    displayName = "GPT-4o",
                )
            apiProviderUseCases.saveApiProviderDraft.result =
                Result.success(
                    ApiProviderDraftSaveResult(
                        persistedAsset = persisted,
                        createdPreset = createdPreset,
                        linkedExistingAssetDisplayName = "Existing",
                    ),
                )
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft = asset(credentialsId = "", credentialAlias = "draft-alias"),
                        selectedReusableApiCredentialAlias = "vaulted:cred-9",
                        connectionTestStatus = ApiConnectionTestStatus.SUCCESS,
                        connectionTestFingerprint = "fp",
                    ),
                )
            val currentApiKey = MutableStateFlow("")
            var successAsset: ApiModelAssetUi? = null
            var successPreset: ApiModelConfigUi? = null
            var snackbar: String? = null

            coordinator.onSaveApiCredentials(
                scope = this,
                apiState = apiState,
                currentApiKey = currentApiKey,
                onSuccess = { a, p ->
                    successAsset = a
                    successPreset = p
                },
                onShowSnackbar = { snackbar = it },
            )
            advanceUntilIdle()

            val call = apiProviderUseCases.saveApiProviderDraft.calls.single()
            assertEquals("vaulted:cred-9", call.credentialAlias)
            assertNull(call.sourceCredentialAlias)
            assertEquals(ApiCredentialsId(""), call.id)
            assertEquals("saved-cred", apiState.value.selectedAsset?.credentialsId)
            assertEquals("saved-cred", apiState.value.assetDraft?.credentialsId)
            assertEquals("preset-1", successPreset?.id)
            assertEquals("saved-cred", successAsset?.credentialsId)
            assertEquals(
                ApiModelDiscoveryScope(ApiProvider.OPENAI, "", "openai-alias"),
                apiState.value.discoveredApiModelScope,
            )
            assertEquals(ApiConnectionTestStatus.IDLE, apiState.value.connectionTestStatus)
            assertNull(apiState.value.connectionTestFingerprint)
            assertNull(apiState.value.selectedReusableApiCredentialAlias)
            assertEquals("Automatically linked to \"Existing\" API Model", snackbar)
            assertEquals("", currentApiKey.value)
        }

    @Test
    fun `onDeleteApiModelAsset routes through deletion helper with ApiProvider target`() =
        runTest {
            deletionUseCases.prepareModelDeletion.result = PreparedModelDeletion.BlockedLastModel
            val deletionState = MutableStateFlow(DeletionTransientState())
            var succeeded = false

            coordinator.onDeleteApiModelAsset(this, deletionState, ApiCredentialsId("cred-9")) { succeeded = true }
            advanceUntilIdle()

            assertEquals(
                listOf(ModelDeletionTarget.ApiProvider(ApiCredentialsId("cred-9"))),
                deletionUseCases.prepareModelDeletion.calls,
            )
            assertTrue(deletionState.value.showLastModelAlert)
            assertFalse(succeeded)
        }
}
