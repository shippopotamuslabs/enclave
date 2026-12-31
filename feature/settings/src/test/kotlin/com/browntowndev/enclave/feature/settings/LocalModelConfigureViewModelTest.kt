package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.settings.*
import com.browntowndev.enclave.application.usecase.settings.SettingsMemoriesUseCasesImpl
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.download.FakeDownloadWorkObserverPort
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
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
 * ENC-525: Local Model configure handler tests for
 * [LocalModelConfigureViewModel]. The two save tests moved from
 * SettingsViewModelTest when the handlers moved; assertions are
 * unchanged from the originals. Selection entry points that stayed on
 * SettingsViewModel (onSelectLocalModelAsset, onSelectLocalModelConfig,
 * onShowModelConfigSheet) are driven through the shared
 * [LocalModelConfigureStateHolder] via [SettingsLocalModelsDelegate],
 * exactly as the SettingsViewModel wrappers invoke them.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class LocalModelConfigureViewModelTest {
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

    private val saveLocalModelPresetCalls get() = saveLocalModelPresetUseCase.calls.map { it.first }

    private lateinit var settingsUseCases: SettingsUseCases
    private lateinit var apiProvidersDelegate: SettingsApiProvidersDelegate
    private lateinit var localModelsDelegate: SettingsLocalModelsDelegate
    private lateinit var byokState: ByokConfigureStateHolder
    private lateinit var localModelHolder: LocalModelConfigureStateHolder
    private lateinit var viewModel: LocalModelConfigureViewModel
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

        localModelsDelegate =
            SettingsLocalModelsDelegate(settingsUseCases.localModels, deletionHelper, errorHandler)

        byokState = ByokConfigureStateHolder()
        localModelHolder = LocalModelConfigureStateHolder()
        viewModel = createViewModel(localModelHolder)
        subscriptionScope =
            TestScope(UnconfinedTestDispatcher()).apply {
                launch { viewModel.uiState.collect {} }
            }
    }

    @AfterEach
    fun tearDown() {
        subscriptionScope?.cancel()
        subscriptionScope = null
    }

    private fun createViewModel(holder: LocalModelConfigureStateHolder): LocalModelConfigureViewModel =
        LocalModelConfigureViewModel(
            localModelsDelegate = localModelsDelegate,
            settingsUseCases = settingsUseCases,
            settingsUiStateFactory = buildSettingsUiStateFactory(),
            observeDownloadWorkUseCase = ObserveDownloadWorkUseCase(FakeDownloadWorkObserverPort()),
            localModelHolder = holder,
            byokState = byokState,
        )

    @Test
    fun `onSaveLocalModelConfig calls use case`() =
        runTest {
            val asset = MockSettingsData.localModels.first()
            val config = LocalModelConfigUi(displayName = "Config 1")

            var successCalls = 0
            localModelsDelegate.onSelectLocalModelAsset(localModelHolder.localModelsState, asset)
            localModelsDelegate.onSelectLocalModelConfig(localModelHolder.localModelsState, config)
            viewModel.onSaveLocalModelConfig(onSuccess = { successCalls++ })
            advanceUntilIdle()

            assertEquals(listOf(LocalModelId(asset.metadataId)), saveLocalModelPresetCalls)
            assertEquals(1, successCalls)
        }

    @Test
    fun `onSaveLocalModelConfig works after sheet dismissed`() =
        runTest {
            val asset = MockSettingsData.localModels.first()
            val config =
                LocalModelConfigUi(
                    localModelId = asset.metadataId,
                    displayName = "My Preset",
                    contextWindow = "4096",
                )

            localModelsDelegate.onSelectLocalModelAsset(localModelHolder.localModelsState, asset)
            localModelsDelegate.onSelectLocalModelConfig(localModelHolder.localModelsState, config)
            localModelsDelegate.onShowModelConfigSheet(localModelHolder.localModelsState, false)

            var successCalls = 0
            viewModel.onSaveLocalModelConfig(onSuccess = { successCalls++ })
            advanceUntilIdle()

            assertEquals(listOf(LocalModelId(asset.metadataId)), saveLocalModelPresetCalls)
            assertEquals(1, successCalls)
        }

    @Test
    fun `holder reset restores localModelsState default`() =
        runTest {
            localModelHolder.localModelsState.value =
                LocalModelsTransientState(isSheetOpen = true)

            localModelHolder.reset()

            assertEquals(LocalModelsTransientState(), localModelHolder.localModelsState.value)
        }

    @Test
    fun `localModelEditor resolves selected asset from real local assets`() =
        runTest {
            localModelAssetsStateFlow.value = listOf(liteRtAsset())
            localModelHolder.localModelsState.value =
                LocalModelsTransientState(
                    configDraft = LocalModelConfigUi(localModelId = "gemma", displayName = "Fast"),
                )
            advanceUntilIdle()

            val selected = viewModel.uiState.value.localModelEditor.selectedAsset
            assertEquals("gemma", selected?.metadataId)
            assertEquals("LiteRT", selected?.format)
        }

    private fun liteRtAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("gemma"),
                    displayName = "Gemma 4 E4B",
                    huggingFaceModelName = "litert-community/gemma-4-E4B-it-litert-lm",
                    remoteFileName = "gemma-4-E4B-it.litertlm",
                    localFileName = "gemma-4-E4B-it.litertlm",
                    sha256 = "gemma-sha",
                    sizeInBytes = 100L,
                    modelFileFormat = ModelFileFormat.LITERTLM,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId("cfg-1"),
                        localModelId = LocalModelId("gemma"),
                        displayName = "Fast",
                        maxTokens = 2048,
                        contextWindow = 8192,
                        temperature = 0.7,
                        topP = 0.9,
                        topK = 40,
                        repetitionPenalty = 1.0,
                        systemPrompt = "",
                    ),
                ),
        )
}
