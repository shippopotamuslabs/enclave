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
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-521 slice 4: Media configure handler tests for
 * [MediaConfigureViewModel], mirroring LiveVoiceConfigureViewModelTest.
 * The two fetch tests moved from SettingsViewModelTest when the handlers
 * moved; assertions are unchanged from the originals. Selection entry
 * points that stayed on SettingsViewModel
 * (onStartCreateMediaProviderAsset, onSelectMediaProviderAsset) are
 * driven through the shared [MediaConfigureStateHolder] via
 * [SettingsApiProvidersDelegate], exactly as the SettingsViewModel
 * wrappers invoke them.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class MediaConfigureViewModelTest {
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
    private val saveMediaProviderCalls get() = saveMediaProviderUseCase.calls
    private val setDefaultModelCalls get() = setDefaultModelUseCase.calls
    private val clearDefaultModelCalls get() = clearDefaultModelUseCase.calls

    private lateinit var settingsUseCases: SettingsUseCases
    private lateinit var apiProvidersDelegate: SettingsApiProvidersDelegate
    private lateinit var byokState: ByokConfigureStateHolder
    private lateinit var mediaHolder: MediaConfigureStateHolder
    private lateinit var viewModel: MediaConfigureViewModel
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
        mediaHolder = MediaConfigureStateHolder()
        viewModel = createViewModel(mediaHolder)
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

    private fun createViewModel(holder: MediaConfigureStateHolder): MediaConfigureViewModel =
        MediaConfigureViewModel(
            apiProvidersDelegate = apiProvidersDelegate,
            settingsUseCases = settingsUseCases,
            settingsUiStateFactory = buildSettingsUiStateFactory(),
            errorHandler = errorHandler,
            mediaHolder = holder,
            byokState = byokState,
        )

    @Test
    fun `onFetchMediaModels for xAI and IMAGE should return grok models`() =
        runTest {
            val xaiModels =
                listOf(
                    DiscoveredApiModel(id = "grok-2", isImageGenerationCapable = true, isVideoGenerationCapable = true),
                    DiscoveredApiModel(id = "grok-2-1212", isImageGenerationCapable = true, isVideoGenerationCapable = true),
                    DiscoveredApiModel(id = "grok-beta", isImageGenerationCapable = true, isVideoGenerationCapable = true),
                    DiscoveredApiModel(id = "gpt-4o", isChatCapable = true), // Should be filtered out
                )

            discoverApiModelsUseCase.result =
                ApiModelDiscoveryResult(
                    models = xaiModels,
                    scope =
                        ApiModelDiscoveryScope(
                            provider = ApiProvider.XAI,
                            baseUrl = "",
                            credentialAlias = "xai-alias",
                        ),
                )

            // Mock starting media creation for xAI IMAGE
            apiProvidersDelegate.onStartCreateMediaProviderAsset(mediaHolder.mediaState)
            viewModel.onMediaAssetFieldChange(
                MediaProviderAssetUi(
                    displayName = "xAI Images",
                    provider = ApiProvider.XAI.toAssignmentUi(),
                    capability = MediaCapability.IMAGE.toAssignmentUi(),
                    credentialAlias = "xai-alias",
                ),
            )
            viewModel.onApiKeyChange("xai-key")

            viewModel.onFetchMediaModels()
            advanceUntilIdle()

            val discoveredModels = viewModel.uiState.value.mediaProviderEditor.discovery.models

            assertTrue(
                discoveredModels.any { it.modelId.contains("grok") },
                "Expected grok models to be discovered, but found: ${discoveredModels.map { it.modelId }}",
            )
            assertEquals(3, discoveredModels.size)
        }

    @Test
    fun `onFetchMediaModels discovers models from media draft`() =
        runTest {
            val mediaAsset =
                MediaProviderAssetUi(
                    displayName = "DALL-E 3",
                    provider = ApiProvider.OPENAI.toAssignmentUi(),
                    capability = MediaCapability.IMAGE.toAssignmentUi(),
                    credentialAlias = "media-alias",
                )

            discoverApiModelsUseCase.result =
                ApiModelDiscoveryResult(
                    models =
                        listOf(
                            DiscoveredApiModel(id = "dall-e-3", isImageGenerationCapable = true),
                            DiscoveredApiModel(id = "gpt-4o"), // Filtered out: not image capable
                        ),
                    scope =
                        ApiModelDiscoveryScope(
                            provider = ApiProvider.OPENAI,
                            baseUrl = "",
                            credentialAlias = "media-alias",
                        ),
                )

            apiProvidersDelegate.onSelectMediaProviderAsset(
                this,
                mediaHolder.mediaState,
                byokState.apiState,
                byokState.currentApiKey,
                mediaAsset,
            )
            viewModel.onFetchMediaModels()
            advanceUntilIdle()

            assertTrue(
                discoverModelsCalls.any {
                    it.provider == ApiProvider.OPENAI && it.credentialAlias == "media-alias"
                },
            )
            // Only the image-capable model survives the media discovery filter.
            assertEquals(
                listOf("dall-e-3"),
                viewModel.uiState.value.mediaProviderEditor.discovery.models
                    .map { it.modelId },
            )
        }

    @Test
    fun `onSaveMediaProvider sets default model when useAsDefault is true`() =
        runTest {
            apiProvidersDelegate.onStartCreateMediaProviderAsset(mediaHolder.mediaState)
            viewModel.onMediaAssetFieldChange(
                MediaProviderAssetUi(
                    displayName = "OpenAI Images",
                    provider = ApiProvider.OPENAI.toAssignmentUi(),
                    capability = MediaCapability.IMAGE.toAssignmentUi(),
                    useAsDefault = true,
                ),
            )

            viewModel.onSaveMediaProvider(onSuccess = {})
            advanceUntilIdle()

            assertEquals(1, saveMediaProviderCalls.size)
            assertEquals("OpenAI Images", saveMediaProviderCalls.single().first.displayName)
            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        ModelType.IMAGE_GENERATION,
                        DefaultModelTarget.Media(MediaProviderId("")),
                    ),
                ),
                setDefaultModelCalls,
            )
        }

    @Test
    fun `onMediaAssetFieldChange sets default immediately for existing provider`() =
        runTest {
            val mediaId = MediaProviderId("existing-media-id")
            val existingAsset =
                MediaProviderAssetUi(
                    id = mediaId.value,
                    displayName = "Existing Media",
                    useAsDefault = false,
                )

            apiProvidersDelegate.onSelectMediaProviderAsset(
                this,
                mediaHolder.mediaState,
                byokState.apiState,
                byokState.currentApiKey,
                existingAsset,
            )

            viewModel.onMediaAssetFieldChange(existingAsset.copy(useAsDefault = true))
            advanceUntilIdle()

            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        ModelType.IMAGE_GENERATION,
                        DefaultModelTarget.Media(mediaId),
                    ),
                ),
                setDefaultModelCalls,
            )
            assertEquals(
                true,
                viewModel.uiState.value.mediaProviderEditor.assetDraft
                    ?.useAsDefault,
            )
        }

    @Test
    fun `onMediaAssetFieldChange clears default immediately for existing provider`() =
        runTest {
            val mediaId = MediaProviderId("existing-media-id")
            val existingAsset =
                MediaProviderAssetUi(
                    id = mediaId.value,
                    displayName = "Existing Media",
                    useAsDefault = true,
                )

            apiProvidersDelegate.onSelectMediaProviderAsset(
                this,
                mediaHolder.mediaState,
                byokState.apiState,
                byokState.currentApiKey,
                existingAsset,
            )

            viewModel.onMediaAssetFieldChange(existingAsset.copy(useAsDefault = false))
            advanceUntilIdle()

            assertEquals(listOf(ModelType.IMAGE_GENERATION), clearDefaultModelCalls)
            assertEquals(
                false,
                viewModel.uiState.value.mediaProviderEditor.assetDraft
                    ?.useAsDefault,
            )
        }

    @Test
    fun `holder reset restores mediaState default`() =
        runTest {
            mediaHolder.mediaState.value =
                MediaProvidersTransientState(
                    isSheetOpen = true,
                    modelSearchQuery = "query",
                    modelProviderFilters = setOf("google"),
                )

            mediaHolder.reset()

            assertEquals(MediaProvidersTransientState(), mediaHolder.mediaState.value)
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
