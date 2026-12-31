package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.settings.*
import com.browntowndev.enclave.application.usecase.settings.SettingsMemoriesUseCasesImpl
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-521 slice 3: Live Voice configure handler tests for
 * [LiveVoiceConfigureViewModel], mirroring TtsConfigureViewModelTest.
 * Selection entry points that stayed on SettingsViewModel
 * (onStartCreateLiveVoiceProviderAsset, onSelectLiveVoiceProviderAsset)
 * are driven through the shared [LiveVoiceConfigureStateHolder] via
 * [SettingsApiProvidersDelegate], exactly as the SettingsViewModel
 * wrappers invoke them.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class LiveVoiceConfigureViewModelTest {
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
    private val getLiveVoiceProvidersUseCase = FakeGetLiveVoiceProvidersUseCase()
    private val saveLiveVoiceProviderUseCase = FakeSaveLiveVoiceProviderUseCase()
    private val deleteLiveVoiceProviderUseCase = FakeDeleteLiveVoiceProviderUseCase()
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

    private val discoverModelsCalls get() = discoverApiModelsUseCase.calls
    private val saveLiveVoiceProviderCalls get() = saveLiveVoiceProviderUseCase.calls
    private val setDefaultModelCalls get() = setDefaultModelUseCase.calls
    private val clearDefaultModelCalls get() = clearDefaultModelUseCase.calls

    private lateinit var settingsUseCases: SettingsUseCases
    private lateinit var apiProvidersDelegate: SettingsApiProvidersDelegate
    private lateinit var byokState: ByokConfigureStateHolder
    private lateinit var liveVoiceHolder: LiveVoiceConfigureStateHolder
    private lateinit var viewModel: LiveVoiceConfigureViewModel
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
                liveVoice =
                    SettingsLiveVoiceUseCasesImpl(
                        getLiveVoiceProviders = getLiveVoiceProvidersUseCase,
                        saveLiveVoiceProvider = saveLiveVoiceProviderUseCase,
                        deleteLiveVoiceProvider = deleteLiveVoiceProviderUseCase,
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

        byokState = ByokConfigureStateHolder()
        liveVoiceHolder = LiveVoiceConfigureStateHolder()
        viewModel = createViewModel(liveVoiceHolder)
        subscribe(viewModel)
    }

    @AfterEach
    fun tearDown() {
        subscriptionScope?.cancel()
        subscriptionScope = null
    }

    private fun createViewModel(holder: LiveVoiceConfigureStateHolder): LiveVoiceConfigureViewModel =
        LiveVoiceConfigureViewModel(
            apiProvidersDelegate = apiProvidersDelegate,
            settingsUseCases = settingsUseCases,
            settingsUiStateFactory = buildSettingsUiStateFactory(),
            errorHandler = errorHandler,
            liveVoiceHolder = holder,
            byokState = byokState,
        )

    private fun subscribe(target: LiveVoiceConfigureViewModel) {
        subscriptionScope?.cancel()
        subscriptionScope =
            TestScope(UnconfinedTestDispatcher()).apply {
                launch { target.uiState.collect {} }
            }
    }

    @Test
    fun `onFetchLiveVoiceModels discovers models from Live Voice draft`() =
        runTest {
            discoverApiModelsUseCase.result =
                ApiModelDiscoveryResult(
                    models =
                        listOf(
                            DiscoveredApiModel(id = "audio-model", isAudioGenerationCapable = true),
                            DiscoveredApiModel(id = "gemini-live-1"),
                            DiscoveredApiModel(id = "gemini-pro"),
                        ),
                    scope =
                        ApiModelDiscoveryScope(
                            provider = ApiProvider.GOOGLE,
                            baseUrl = "",
                            credentialAlias = null,
                        ),
                )

            apiProvidersDelegate.onStartCreateLiveVoiceProviderAsset(liveVoiceHolder.liveVoiceState)
            viewModel.onLiveVoiceAssetFieldChange(
                LiveVoiceProviderAssetUi(
                    displayName = "Google Live Voice",
                    provider = ApiProvider.GOOGLE.toAssignmentUi(),
                    voiceName = "Zephyr",
                ),
            )
            viewModel.onApiKeyChange("google-key")

            viewModel.onFetchLiveVoiceModels()
            advanceUntilIdle()

            assertEquals(1, discoverModelsCalls.size)
            assertEquals(ApiProvider.GOOGLE, discoverModelsCalls.single().provider)
            assertEquals("google-key", discoverModelsCalls.single().currentApiKey)
            assertEquals(null, discoverModelsCalls.single().credentialAlias)
            assertEquals(null, discoverModelsCalls.single().selectedModelId)
            assertEquals(
                listOf("audio-model", "gemini-live-1"),
                viewModel.uiState.value.liveVoiceProviderEditor.discovery.models
                    .map { it.modelId },
            )
        }

    @Test
    fun `onSaveLiveVoiceProvider sets default model when useAsDefault is true`() =
        runTest {
            val liveVoiceId = LiveVoiceProviderId("new-livevoice-id")
            saveLiveVoiceProviderUseCase.result = Result.success(liveVoiceId)

            apiProvidersDelegate.onStartCreateLiveVoiceProviderAsset(liveVoiceHolder.liveVoiceState)
            viewModel.onLiveVoiceAssetFieldChange(
                LiveVoiceProviderAssetUi(
                    displayName = "Google Live Voice",
                    provider = ApiProvider.GOOGLE.toAssignmentUi(),
                    voiceName = "Zephyr",
                    useAsDefault = true,
                ),
            )

            viewModel.onSaveLiveVoiceProvider(onSuccess = {})
            advanceUntilIdle()

            assertEquals(1, saveLiveVoiceProviderCalls.size)
            assertEquals("Google Live Voice", saveLiveVoiceProviderCalls.single().displayName)
            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        ModelType.LIVE_VOICE,
                        DefaultModelTarget.LiveVoice(liveVoiceId),
                    ),
                ),
                setDefaultModelCalls,
            )
        }

    @Test
    fun `onLiveVoiceAssetFieldChange sets default immediately for existing provider`() =
        runTest {
            val liveVoiceId = LiveVoiceProviderId("existing-livevoice-id")
            val existingAsset =
                LiveVoiceProviderAssetUi(
                    id = liveVoiceId.value,
                    displayName = "Existing Live Voice",
                    useAsDefault = false,
                )

            apiProvidersDelegate.onSelectLiveVoiceProviderAsset(
                this,
                liveVoiceHolder.liveVoiceState,
                byokState.currentApiKey,
                existingAsset,
            )

            viewModel.onLiveVoiceAssetFieldChange(existingAsset.copy(useAsDefault = true))
            advanceUntilIdle()

            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        ModelType.LIVE_VOICE,
                        DefaultModelTarget.LiveVoice(liveVoiceId),
                    ),
                ),
                setDefaultModelCalls,
            )
            assertEquals(
                true,
                viewModel.uiState.value.liveVoiceProviderEditor.assetDraft
                    ?.useAsDefault,
            )
        }

    @Test
    fun `onLiveVoiceAssetFieldChange clears default immediately for existing provider`() =
        runTest {
            val liveVoiceId = LiveVoiceProviderId("existing-livevoice-id")
            val existingAsset =
                LiveVoiceProviderAssetUi(
                    id = liveVoiceId.value,
                    displayName = "Existing Live Voice",
                    useAsDefault = true,
                )

            apiProvidersDelegate.onSelectLiveVoiceProviderAsset(
                this,
                liveVoiceHolder.liveVoiceState,
                byokState.currentApiKey,
                existingAsset,
            )

            viewModel.onLiveVoiceAssetFieldChange(existingAsset.copy(useAsDefault = false))
            advanceUntilIdle()

            assertEquals(listOf(ModelType.LIVE_VOICE), clearDefaultModelCalls)
            assertEquals(
                false,
                viewModel.uiState.value.liveVoiceProviderEditor.assetDraft
                    ?.useAsDefault,
            )
        }

    @Test
    fun `holder reset restores liveVoiceState default`() =
        runTest {
            liveVoiceHolder.liveVoiceState.value =
                LiveVoiceProvidersTransientState(
                    isSheetOpen = true,
                    modelSearchQuery = "query",
                    modelProviderFilters = setOf("google"),
                )

            liveVoiceHolder.reset()

            assertEquals(LiveVoiceProvidersTransientState(), liveVoiceHolder.liveVoiceState.value)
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
}
