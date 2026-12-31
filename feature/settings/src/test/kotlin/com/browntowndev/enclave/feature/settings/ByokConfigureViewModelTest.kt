package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.settings.*
import com.browntowndev.enclave.application.usecase.settings.SettingsMemoriesUseCasesImpl
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-521: BYOK configure handler tests moved from SettingsViewModelTest when
 * the handlers moved to [ByokConfigureViewModel]. Selection entry points that
 * stayed on SettingsViewModel (onStartCreateApiModelAsset,
 * onSelectApiModelAsset, onSelectApiModelConfig) are driven through the
 * shared [ByokConfigureStateHolder] via [SettingsApiProvidersDelegate],
 * exactly as the SettingsViewModel wrappers invoked them.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ByokConfigureViewModelTest {
    private val getSettingsUseCase = FakeGetSettingsUseCase()
    private val updateThemeUseCase = FakeUpdateThemeUseCase()
    private val updateHapticResponseUseCase = FakeUpdateHapticResponseUseCase()
    private val updateCustomizationEnabledUseCase = FakeUpdateCustomizationEnabledUseCase()
    private val updateSelectedPromptOptionUseCase = FakeUpdateSelectedPromptOptionUseCase()
    private val updateCustomPromptTextUseCase = FakeUpdateCustomPromptTextUseCase()
    private val updateAllowMemoriesUseCase = FakeUpdateAllowMemoriesUseCase()
    private val updateSearchEnabledUseCase = FakeUpdateSearchEnabledUseCase()
    private val updateXSearchEnabledUseCase = FakeUpdateXSearchEnabledUseCase()
    private val saveTavilyApiKeyUseCase = FakeSaveTavilyApiKeyUseCase()
    private val clearTavilyApiKeyUseCase = FakeClearTavilyApiKeyUseCase()
    private val saveXApiKeyUseCase = FakeSaveXApiKeyUseCase()
    private val clearXApiKeyUseCase = FakeClearXApiKeyUseCase()
    private val saveCacMcpPasswordUseCase = FakeSaveCacMcpPasswordUseCase()
    private val clearCacMcpPasswordUseCase = FakeClearCacMcpPasswordUseCase()
    private val saveCacConfigUseCase = FakeSaveCacConfigUseCase()
    private val clearCacConfigUseCase = FakeClearCacConfigUseCase()
    private val updateBackgroundInferenceEnabledUseCase = FakeUpdateBackgroundInferenceEnabledUseCase()
    private val updateAutomaticErrorTrackingEnabledUseCase = FakeUpdateAutomaticErrorTrackingEnabledUseCase()
    private val getLocalModelAssetsUseCase = FakeGetLocalModelAssetsUseCase()
    private val getRestorableLocalModelsUseCase = FakeGetRestorableLocalModelsUseCase()
    private val saveLocalModelPresetUseCase = FakeSaveLocalModelPresetUseCase()
    private val reDownloadModelUseCase = FakeReDownloadModelUseCase()
    private val getModelPacksForSettingsUseCase = FakeGetModelPacksForSettingsUseCase()
    private val optionalPackDecisionPort = FakeOptionalPackDecisionPort()
    private val modelDownloadOrchestrator = FakeModelDownloadOrchestrator()
    private val getApiModelAssetsUseCase = FakeGetApiModelAssetsUseCase()
    private val saveApiProviderDraftUseCase = FakeSaveApiProviderDraftUseCase()
    private val saveApiPresetUseCase = FakeSaveApiPresetUseCase()
    private val discoverApiModelsUseCase = FakeDiscoverApiModelsUseCase()
    private val applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase()
    private val getDefaultModelsUseCase = FakeGetDefaultModelsUseCase()
    private val setDefaultModelUseCase = FakeSetDefaultModelUseCase()
    private val resolveAssignedModelSelectionUseCase = FakeResolveAssignedModelSelectionUseCase()
    private val clearDefaultModelUseCase = FakeClearDefaultModelUseCase()
    private val enabledModelsPort = FakeEnabledModelsPort()
    private val prepareModelDeletionUseCase = FakePrepareModelDeletionUseCase()
    private val executeModelDeletionWithReassignmentUseCase = FakeExecuteModelDeletionWithReassignmentUseCase()
    private val getTtsProvidersUseCase = FakeGetTtsProvidersUseCase()
    private val saveTtsProviderUseCase = FakeSaveTtsProviderUseCase()
    private val deleteTtsProviderUseCase = FakeDeleteTtsProviderUseCase()
    private val getMediaProvidersUseCase = FakeGetMediaProvidersUseCase()
    private val saveMediaProviderUseCase = FakeSaveMediaProviderUseCase()
    private val deleteMediaProviderUseCase = FakeDeleteMediaProviderUseCase()
    private val loginWithGoogleUseCase = FakeLoginWithGoogleUseCase()
    private val logoutUseCase = FakeLogoutUseCase()
    private val getAuthStateUseCase = FakeGetAuthStateUseCase()
    private val memoriesRepository = com.browntowndev.enclave.core.testing.FakeMemoriesPort()
    private val apiModelAssetUiMapper = ApiModelAssetUiMapper()
    private val reassignmentOptionUiMapper = ReassignmentOptionUiMapper()
    private val errorHandler = FakeViewModelErrorHandler()
    private val localModelAssetsStateFlow = MutableStateFlow<List<LocalModelAsset>>(emptyList())
    private val settingsFlow = MutableStateFlow(SettingsData())

    private lateinit var settingsUseCases: SettingsUseCases
    private lateinit var apiProvidersDelegate: SettingsApiProvidersDelegate
    private lateinit var searchDelegate: SettingsSearchDelegate
    private lateinit var byokState: ByokConfigureStateHolder
    private lateinit var viewModel: ByokConfigureViewModel
    private lateinit var apiAssetsFlow: MutableStateFlow<List<ApiModelAsset>>
    private var subscriptionScope: TestScope? = null

    @BeforeEach
    fun setup() {
        getSettingsUseCase.flow = settingsFlow
        getLocalModelAssetsUseCase.flow = localModelAssetsStateFlow
        val apiAssets =
            MockSettingsData.apiModels.map { uiAsset ->
                ApiModelAsset(
                    credentials =
                        ApiCredentials(
                            id = ApiCredentialsId(uiAsset.credentialsId),
                            displayName = uiAsset.displayName,
                            provider = uiAsset.provider.toDomain(),
                            baseUrl = uiAsset.baseUrl,
                            credentialAlias = uiAsset.credentialAlias,
                        ),
                    configurations =
                        uiAsset.configurations.map { config ->
                            ApiModelConfiguration(
                                id = ApiModelConfigurationId(config.id),
                                apiCredentialsId = ApiCredentialsId(config.credentialsId),
                                modelId = config.modelId,
                                isMultimodal = config.isMultimodal,
                                displayName = config.displayName,
                            )
                        },
                )
            }
        apiAssetsFlow = MutableStateFlow(apiAssets)
        getApiModelAssetsUseCase.flow = apiAssetsFlow

        val updateSearchProviderUseCase = FakeUpdateSearchProviderUseCase()
        val saveExaApiKeyUseCase = FakeSaveExaApiKeyUseCase()
        val clearExaApiKeyUseCase = FakeClearExaApiKeyUseCase()
        val updateShowSearchProviderSwitchAlertUseCase = FakeUpdateShowSearchProviderSwitchAlertUseCase()
        val observeActiveUtilityModelsUseCase = FakeObserveActiveUtilityModelsUseCase()
        val dataControlsUseCases = FakeSettingsDataControlsUseCases()
        val enabledModelsPair = enabledModelsTestPair(enabledModelsPort)

        settingsUseCases =
            SettingsUseCasesImpl(
                preferences =
                    SettingsPreferencesUseCasesImpl(
                        getSettings = getSettingsUseCase,
                        updateTheme = updateThemeUseCase,
                        updateHapticResponse = updateHapticResponseUseCase,
                        updateCustomizationEnabled = updateCustomizationEnabledUseCase,
                        updateSelectedPromptOption = updateSelectedPromptOptionUseCase,
                        updateCustomPromptText = updateCustomPromptTextUseCase,
                        updateAllowMemories = updateAllowMemoriesUseCase,
                        updateSearchEnabled = updateSearchEnabledUseCase,
                        updateSearchProvider = updateSearchProviderUseCase,
                        saveTavilyApiKey = saveTavilyApiKeyUseCase,
                        clearTavilyApiKey = clearTavilyApiKeyUseCase,
                        saveExaApiKey = saveExaApiKeyUseCase,
                        clearExaApiKey = clearExaApiKeyUseCase,
                        updateXSearchEnabled = updateXSearchEnabledUseCase,
                        saveXApiKey = saveXApiKeyUseCase,
                        clearXApiKey = clearXApiKeyUseCase,
                        updateShowSearchProviderSwitchAlert = updateShowSearchProviderSwitchAlertUseCase,
                        updateBackgroundInferenceEnabled = updateBackgroundInferenceEnabledUseCase,
                        updateAutomaticErrorTrackingEnabled = updateAutomaticErrorTrackingEnabledUseCase,
                        saveCacMcpPassword = saveCacMcpPasswordUseCase,
                        clearCacMcpPassword = clearCacMcpPasswordUseCase,
                        saveCacConfig = saveCacConfigUseCase,
                        clearCacConfig = clearCacConfigUseCase,
                        updateTranscriptionMode = FakeUpdateTranscriptionModeUseCase(),
                        updateDictationStyle = FakeUpdateDictationStyleUseCase(),
                    ),
                localModels =
                    SettingsLocalModelUseCasesImpl(
                        getLocalModelAssets = getLocalModelAssetsUseCase,
                        getRestorableLocalModels = getRestorableLocalModelsUseCase,
                        saveLocalModelPreset = saveLocalModelPresetUseCase,
                        reDownloadModel = reDownloadModelUseCase,
                        getModelPacksForSettings = getModelPacksForSettingsUseCase,
                        getLocalModelPresenceForSettings = FakeGetLocalModelPresenceForSettingsUseCase(),
                        observeActiveUtilityModels = observeActiveUtilityModelsUseCase,
                        reDownloadModelPack = FakeReDownloadModelPackUseCase(),
                        deleteModelPack = FakeDeleteModelPackUseCase(),
                        observeOptionalPackDecisions =
                            FakeObserveOptionalPackDecisionsUseCase(optionalPackDecisionPort),
                        observeFailedDownloadShas =
                            FakeObserveFailedDownloadShasUseCase(modelDownloadOrchestrator),
                    ),
                apiProviders =
                    SettingsApiProviderUseCasesImpl(
                        getApiModelAssets = getApiModelAssetsUseCase,
                        saveApiProviderDraft = saveApiProviderDraftUseCase,
                        saveApiPreset = saveApiPresetUseCase,
                        discoverApiModels = discoverApiModelsUseCase,
                        applyApiModelMetadataDefaults = applyApiModelMetadataDefaultsUseCase,
                        testApiProviderConnection = FakeTestApiProviderConnectionUseCase(),
                    ),
                assignments =
                    SettingsAssignmentUseCasesImpl(
                        getDefaultModels = getDefaultModelsUseCase,
                        setDefaultModel = setDefaultModelUseCase,
                        clearDefaultModel = clearDefaultModelUseCase,
                        resolveAssignedModelSelection = resolveAssignedModelSelectionUseCase,
                        observeEnabledModels = enabledModelsPair.observeEnabledModels,
                        setModelEnabled = enabledModelsPair.setModelEnabled,
                        observeByokEnabledModels = enabledModelsPair.observeByokEnabledModels,
                        setByokModelEnabled = enabledModelsPair.setByokModelEnabled,
                        observeLocalEnabledModels = enabledModelsPair.observeLocalEnabledModels,
                        setLocalModelEnabled = enabledModelsPair.setLocalModelEnabled,
                        observeProvidedMediaEnabledModels = enabledModelsPair.observeProvidedMediaEnabledModels,
                        setProvidedMediaModelEnabled = enabledModelsPair.setProvidedMediaModelEnabled,
                        observeProvidedMediaCatalog = enabledModelsPair.observeProvidedMediaCatalog,
                        observeProvidedRoster =
                            com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase(
                                fakeProvidedCatalogPort(),
                            com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort(),
                            ),
                    ),
                deletion =
                    SettingsDeletionUseCasesImpl(
                        prepareModelDeletion = prepareModelDeletionUseCase,
                        executeModelDeletionWithReassignment = executeModelDeletionWithReassignmentUseCase,
                    ),
                tts =
                    SettingsTtsUseCasesImpl(
                        getTtsProviders = getTtsProvidersUseCase,
                        saveTtsProvider = saveTtsProviderUseCase,
                        deleteTtsProvider = deleteTtsProviderUseCase,
                    ),
                media =
                    SettingsMediaUseCasesImpl(
                        getMediaProviders = getMediaProvidersUseCase,
                        saveMediaProvider = saveMediaProviderUseCase,
                        deleteMediaProvider = deleteMediaProviderUseCase,
                    ),
                auth =
                    SettingsAuthUseCasesImpl(
                        loginWithGoogle = loginWithGoogleUseCase,
                        logout = logoutUseCase,
                        signOutWithoutLocalTeardown = FakeSignOutWithoutLocalTeardownUseCase(),
                        getAuthState = getAuthStateUseCase,
                    ),
                memories = SettingsMemoriesUseCasesImpl(memoriesRepository),
                dataControls = dataControlsUseCases,
            )

        val deletionHelper = SettingsDeletionHelper(settingsUseCases.deletion, reassignmentOptionUiMapper, errorHandler)
        apiProvidersDelegate =
            createSettingsApiProvidersDelegate(
                apiProviderUseCases = settingsUseCases.apiProviders,
                ttsUseCases = settingsUseCases.tts,
                liveVoiceUseCases = settingsUseCases.liveVoice,
                mediaUseCases = settingsUseCases.media,
                deletionHelper = deletionHelper,
                apiModelAssetUiMapper = apiModelAssetUiMapper,
                errorHandler = errorHandler,
            )
        searchDelegate =
            SettingsSearchDelegate(
                settingsUseCases.preferences,
                com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase(
                    com.browntowndev.enclave.core.testing
                        .FakeCloudSyncPort(),
                ),
                errorHandler,
                com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCaseImpl(
                    com.browntowndev.enclave.core.testing
                        .FakeByokVaultPort(),
                ),
                com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCaseImpl(
                    com.browntowndev.enclave.core.testing
                        .FakeByokVaultPort(),
                ),
            )

        byokState = ByokConfigureStateHolder()
        viewModel = createViewModel(byokState)
        subscribe(viewModel)
    }

    @AfterEach
    fun tearDown() {
        subscriptionScope?.cancel()
        subscriptionScope = null
    }

    private fun createViewModel(state: ByokConfigureStateHolder): ByokConfigureViewModel =
        ByokConfigureViewModel(
            apiProvidersDelegate = apiProvidersDelegate,
            searchDelegate = searchDelegate,
            settingsUseCases = settingsUseCases,
            settingsUiStateFactory = buildSettingsUiStateFactory(),
            errorHandler = errorHandler,
            byokState = state,
        )

    private fun subscribe(target: ByokConfigureViewModel) {
        subscriptionScope?.cancel()
        subscriptionScope =
            TestScope(UnconfinedTestDispatcher()).apply {
                launch { target.uiState.collect {} }
            }
    }

    @Test
    fun `onSaveApiCredentials calls use case and updates state`() =
        runTest {
            val draft =
                MockSettingsData.apiModels.first().copy(
                    credentialsId = "api-1",
                    displayName = "OpenAI",
                )
            val persistedAsset =
                ApiModelAsset(
                    credentials =
                        ApiCredentials(
                            id = ApiCredentialsId(draft.credentialsId),
                            displayName = draft.displayName,
                            provider = draft.provider.toDomain(),
                            baseUrl = draft.baseUrl,
                            credentialAlias = "alias-1",
                        ),
                    configurations = emptyList(),
                )
            saveApiProviderDraftUseCase.result =
                Result.success(
                    ApiProviderDraftSaveResult(
                        persistedAsset = persistedAsset,
                        createdPreset = null,
                    ),
                )

            apiProvidersDelegate.onStartCreateApiModelAsset(byokState.apiState)
            viewModel.onApiModelAssetFieldChange(draft)
            viewModel.onApiKeyChange("")

            viewModel.onSaveApiCredentials(onSuccess = { _, _ -> })
            advanceUntilIdle()

            assertEquals(1, saveApiProviderDraftUseCase.calls.size)
            assertEquals(ApiCredentialsId(draft.credentialsId), saveApiProviderDraftUseCase.calls.single().id)
            assertEquals("", saveApiProviderDraftUseCase.calls.single().apiKey)
            assertEquals(
                "OpenAI",
                viewModel.uiState.value.apiProviderEditor.assetDraft
                    ?.displayName,
            )
        }

    // ENC-1165: a second Save tap during a multi-second save must not
    // start a second save (the double-tap enrolled two credentials).
    @Test
    fun `double tap during save calls save use case once and clears saving on success`() =
        runTest {
            val received = mutableListOf<String>()
            backgroundScope.launch { byokState.snackbarMessages.collect { received += it } }
            val gate = CompletableDeferred<Unit>()
            saveApiProviderDraftUseCase.gate = gate
            val draft =
                MockSettingsData.apiModels.first().copy(
                    credentialsId = "api-1",
                    displayName = "OpenAI",
                )
            val persistedAsset =
                ApiModelAsset(
                    credentials =
                        ApiCredentials(
                            id = ApiCredentialsId(draft.credentialsId),
                            displayName = draft.displayName,
                            provider = draft.provider.toDomain(),
                            baseUrl = draft.baseUrl,
                            credentialAlias = "alias-1",
                        ),
                    configurations = emptyList(),
                )
            saveApiProviderDraftUseCase.result =
                Result.success(
                    ApiProviderDraftSaveResult(
                        persistedAsset = persistedAsset,
                        createdPreset = null,
                    ),
                )
            apiProvidersDelegate.onStartCreateApiModelAsset(byokState.apiState)
            viewModel.onApiModelAssetFieldChange(draft)
            viewModel.onApiKeyChange("")

            var successCount = 0
            viewModel.onSaveApiCredentials(onSuccess = { _, _ -> successCount++ })
            runCurrent()

            // In flight: saving flag set in holder and editor uiState.
            assertEquals(1, saveApiProviderDraftUseCase.calls.size)
            assertEquals(true, byokState.apiState.value.isSavingCredentials)
            assertEquals(true, viewModel.uiState.value.apiProviderEditor.isSavingCredentials)

            // Second tap during flight is a no-op at the delegate level.
            viewModel.onSaveApiCredentials(onSuccess = { _, _ -> successCount++ })
            runCurrent()
            assertEquals(1, saveApiProviderDraftUseCase.calls.size)
            assertEquals(0, successCount)

            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(1, saveApiProviderDraftUseCase.calls.size)
            assertEquals(1, successCount)
            assertEquals(false, byokState.apiState.value.isSavingCredentials)
            assertEquals(false, viewModel.uiState.value.apiProviderEditor.isSavingCredentials)
            assertEquals(listOf("Credentials saved"), received)
        }

    // ENC-1165: on failure the saving flag clears, the error surfaces via
    // the error handler, and onSuccess (navigation) never runs.
    @Test
    fun `failed save clears saving shows error and never invokes onSuccess`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            saveApiProviderDraftUseCase.gate = gate
            saveApiProviderDraftUseCase.result =
                Result.failure(IllegalStateException("boom"))
            val draft =
                MockSettingsData.apiModels.first().copy(
                    credentialsId = "api-1",
                    displayName = "OpenAI",
                )
            apiProvidersDelegate.onStartCreateApiModelAsset(byokState.apiState)
            viewModel.onApiModelAssetFieldChange(draft)
            viewModel.onApiKeyChange("")

            var successCount = 0
            viewModel.onSaveApiCredentials(onSuccess = { _, _ -> successCount++ })
            runCurrent()
            assertEquals(true, byokState.apiState.value.isSavingCredentials)

            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(1, saveApiProviderDraftUseCase.calls.size)
            assertEquals(0, successCount)
            assertEquals(false, byokState.apiState.value.isSavingCredentials)
            assertEquals(false, viewModel.uiState.value.apiProviderEditor.isSavingCredentials)
            assertEquals(listOf("Failed to save credentials"), errorHandler.handledUserMessages)
        }

    // ENC-1165: the post-save destination rule is deterministic.
    @Test
    fun `post-save destination returns to settings only when no preset was created`() {
        assertEquals(true, byokShouldReturnToSettingsAfterCredentialSave(null))
        assertEquals(
            false,
            byokShouldReturnToSettingsAfterCredentialSave(
                MockSettingsData.apiModels.first().configurations.first(),
            ),
        )
    }

    @Test
    fun `onFetchApiModels discovers models from API draft`() =
        runTest {
            val asset = MockSettingsData.apiModels.first()
            val preset = asset.configurations.first()
            discoverApiModelsUseCase.result =
                ApiModelDiscoveryResult(
                    models =
                        listOf(
                            DiscoveredApiModel(id = "gpt-4o"),
                            DiscoveredApiModel(id = "gpt-4o-mini"),
                        ),
                    scope =
                        ApiModelDiscoveryScope(
                            provider = ApiProvider.OPENAI,
                            baseUrl = "",
                            credentialAlias = null,
                        ),
                )

            apiProvidersDelegate.onSelectApiProviderAsset(this, byokState.apiState, byokState.currentApiKey, asset)
            apiProvidersDelegate.onSelectApiModelConfig(byokState.apiState, preset)
            viewModel.onApiKeyChange("secret")
            viewModel.onFetchApiModels()
            advanceUntilIdle()

            assertEquals(ApiProvider.OPENAI, discoverApiModelsUseCase.calls.single().provider)
            assertEquals("secret", discoverApiModelsUseCase.calls.single().currentApiKey)
            assertEquals(asset.credentialAlias, discoverApiModelsUseCase.calls.single().credentialAlias)
            assertEquals(preset.modelId, discoverApiModelsUseCase.calls.single().selectedModelId)
            assertEquals(2, viewModel.uiState.value.apiProviderEditor.discovery.models.size)
            assertEquals(
                "gpt-4o",
                viewModel.uiState.value.apiProviderEditor.discovery.models[0]
                    .modelId,
            )
        }

    @Test
    fun `onSelectReusableApiCredential resolves latest asset flow when uiState is unsubscribed`() =
        runTest {
            val unsubscribedState = ByokConfigureStateHolder()
            val unsubscribedViewModel = createViewModel(unsubscribedState)
            apiAssetsFlow.value =
                apiAssetsFlow.value +
                ApiModelAsset(
                    credentials =
                        ApiCredentials(
                            id = ApiCredentialsId("cred-fresh"),
                            displayName = "Fresh Anthropic",
                            provider = ApiProvider.ANTHROPIC,
                            credentialAlias = "anthropic-fresh",
                        ),
                    configurations = emptyList(),
                )

            apiProvidersDelegate.onStartCreateApiModelAsset(unsubscribedState.apiState)
            apiProvidersDelegate.onApiProviderAssetDraftChange(
                this,
                unsubscribedState.apiState,
                unsubscribedState.currentApiKey,
                ApiModelAssetUi(
                    credentialsId = "",
                    displayName = "Second Anthropic",
                    provider = ApiProvider.ANTHROPIC.toAssignmentUi(),
                    baseUrl = null,
                    credentialAlias = "",
                    configurations = emptyList(),
                ),
            )
            unsubscribedViewModel.onSelectReusableApiCredential("anthropic-fresh")
            advanceUntilIdle()

            subscribe(unsubscribedViewModel)
            runCurrent()

            val editor = unsubscribedViewModel.uiState.value.apiProviderEditor
            assertEquals("anthropic-fresh", editor.selectedReusableCredential?.credentialAlias)
            assertEquals("Fresh Anthropic", editor.selectedReusableCredential?.displayName)
        }

    @Test
    fun `onApiModelAssetFieldChange resets discovery when provider changes`() =
        runTest {
            val asset = MockSettingsData.apiModels.first()
            apiProvidersDelegate.onSelectApiProviderAsset(this, byokState.apiState, byokState.currentApiKey, asset)
            advanceUntilIdle()

            val changedAsset = asset.copy(provider = ApiProvider.ANTHROPIC.toAssignmentUi())
            viewModel.onApiModelAssetFieldChange(changedAsset)
            advanceUntilIdle()

            assertEquals(0, viewModel.uiState.value.apiProviderEditor.discovery.models.size)
            assertEquals(
                ApiProvider.ANTHROPIC.toAssignmentUi(),
                viewModel.uiState.value.apiProviderEditor.assetDraft
                    ?.provider,
            )
        }

    @Test
    fun `holder reset restores transient flows and keeps snackbar channel open`() =
        runTest {
            val received = mutableListOf<String>()
            backgroundScope.launch { byokState.snackbarMessages.collect { received += it } }

            byokState.apiState.value = ApiProvidersTransientState(isSheetOpen = true)
            byokState.searchSkillState.value = SearchSkillTransientState(enabled = true)
            byokState.deletionState.value = DeletionTransientState(showLastModelAlert = true)
            byokState.currentApiKey.value = "api-key"
            byokState.currentTavilyApiKey.value = "tavily-key"
            byokState.currentExaApiKey.value = "exa-key"

            byokState.reset()

            assertEquals(ApiProvidersTransientState(), byokState.apiState.value)
            assertEquals(SearchSkillTransientState(), byokState.searchSkillState.value)
            assertEquals(DeletionTransientState(), byokState.deletionState.value)
            assertEquals("", byokState.currentApiKey.value)
            assertEquals("", byokState.currentTavilyApiKey.value)
            assertEquals("", byokState.currentExaApiKey.value)

            byokState.snackbarChannel.trySend("after-reset")
            advanceUntilIdle()
            assertEquals(listOf("after-reset"), received)
        }

    @Test
    fun `holder reset drains queued snackbar messages`() =
        runTest {
            val received = mutableListOf<String>()
            backgroundScope.launch { byokState.snackbarMessages.collect { received += it } }

            byokState.snackbarChannel.trySend("stale-message")
            byokState.reset()
            advanceUntilIdle()

            assertEquals(emptyList<String>(), received)
        }

    @Test
    fun `snackbar messages sent to holder channel deliver through viewModel flow`() =
        runTest {
            val received = mutableListOf<String>()
            backgroundScope.launch { viewModel.snackbarMessages.collect { received += it } }

            byokState.snackbarChannel.trySend("from-holder")
            advanceUntilIdle()

            assertEquals(listOf("from-holder"), received)
        }

    @Test
    fun `custom header handlers mutate holder preset draft`() =
        runTest {
            val preset = MockSettingsData.apiModels.first().configurations.first()
            byokState.apiState.value = ApiProvidersTransientState(presetDraft = preset.copy(customHeaders = emptyList()))

            viewModel.onAddCustomHeader()
            assertEquals(1, byokState.apiState.value.presetDraft?.customHeaders?.size)

            viewModel.onCustomHeaderChange(0, CustomHeaderUi(key = "X-Api-Key", value = "secret"))
            assertEquals("X-Api-Key", byokState.apiState.value.presetDraft?.customHeaders?.firstOrNull()?.key)
            assertEquals("secret", byokState.apiState.value.presetDraft?.customHeaders?.firstOrNull()?.value)

            viewModel.onAddCustomHeader()
            viewModel.onCleanupCustomHeaders()
            assertEquals(1, byokState.apiState.value.presetDraft?.customHeaders?.size)

            viewModel.onDeleteCustomHeader(0)
            assertEquals(0, byokState.apiState.value.presetDraft?.customHeaders?.size)
        }

    @Test
    fun `second viewModel instance over same holder observes custom header mutation`() =
        runTest {
            val preset = MockSettingsData.apiModels.first().configurations.first()
            byokState.apiState.value = ApiProvidersTransientState(presetDraft = preset.copy(customHeaders = emptyList()))
            val secondViewModel = createViewModel(byokState)

            viewModel.onAddCustomHeader()
            viewModel.onCustomHeaderChange(0, CustomHeaderUi(key = "X-Api-Key", value = "secret"))

            subscribe(secondViewModel)
            runCurrent()

            val customHeaders = secondViewModel.uiState.value.apiProviderEditor.presetDraft?.customHeaders
            assertEquals(1, customHeaders?.size)
            assertEquals("X-Api-Key", customHeaders?.firstOrNull()?.key)
            assertEquals("secret", customHeaders?.firstOrNull()?.value)
        }
}
