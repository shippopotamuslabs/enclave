package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.settings.*
import com.browntowndev.enclave.application.usecase.settings.SettingsMemoriesUseCasesImpl
import com.browntowndev.enclave.core.testing.FakeApiModelCatalogPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.FakeProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.download.FakeDownloadWorkObserverPort
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelSource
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-525: Model Configuration handler tests for
 * [ModelConfigurationViewModel]. No handler tests existed on
 * SettingsViewModel before the extraction, so these cover the moved
 * handlers at the destination ViewModel boundary: dialog show state
 * over the shared [AssignmentStateHolder], set-default recording and
 * dialog close through [SettingsAssignmentsDelegate], and holder
 * reset. The kept-forward onSetDefaultModel on SettingsViewModel
 * shares the same delegate and holder flow.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ModelConfigurationViewModelTest {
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
    private val memoriesRepository =
        com.browntowndev.enclave.core.testing
            .FakeMemoriesPort()
    private val apiModelAssetUiMapper = ApiModelAssetUiMapper()
    private val reassignmentOptionUiMapper = ReassignmentOptionUiMapper()
    private val errorHandler = FakeViewModelErrorHandler()
    private val enabledModelsPort = FakeEnabledModelsPort()
    private val enabledModelsDefaultPort = FakeDefaultModelPort()
    private val localModelAssetsStateFlow = MutableStateFlow<List<LocalModelAsset>>(emptyList())
    private val settingsFlow = MutableStateFlow(SettingsData())

    private val setDefaultModelCalls get() = setDefaultModelUseCase.calls

    private lateinit var settingsUseCases: SettingsUseCases
    private lateinit var apiProvidersDelegate: SettingsApiProvidersDelegate
    private lateinit var assignmentsDelegate: SettingsAssignmentsDelegate
    private lateinit var byokState: ByokConfigureStateHolder
    private lateinit var assignmentHolder: AssignmentStateHolder
    private lateinit var liveCatalogPort: FakeLiveProvidedCatalogPort
    private val mediaCatalogPort = FakeApiModelCatalogPort()
    private val mediaEnabledModelsPort = FakeProvidedMediaEnabledModelsPort()
    private lateinit var viewModel: ModelConfigurationViewModel
    private lateinit var apiAssetsFlow: MutableStateFlow<List<ApiModelAsset>>
    private var subscriptionScope: TestScope? = null

    @BeforeEach
    fun setup() {
        enabledModelsPort.seed(EnabledModelsState())
        getAuthStateUseCase.authState.value = AuthState.Authenticated(UserProfile("uid", null, null, null))
        enabledModelsDefaultPort.emitDefaults(emptyList())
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
        val enabledModelsPair =
            enabledModelsTestPair(
                enabledModelsPort,
                enabledModelsDefaultPort,
                providedMediaEnabledModelsPort = mediaEnabledModelsPort,
                providedMediaCatalogPort = mediaCatalogPort,
            )
        mediaCatalogPort.modelsResult =
            ApiModelCatalogResult(
                models =
                    listOf(
                        DiscoveredApiModel(
                            id = "fal-ai/flux/schnell",
                            name = "Flux Schnell",
                            tasks = setOf(MediaTask.TEXT_TO_IMAGE),
                        ),
                        DiscoveredApiModel(
                            id = "fal-ai/flux/dev",
                            name = "Flux Dev",
                            tasks = setOf(MediaTask.TEXT_TO_IMAGE),
                        ),
                    ),
            )
        liveCatalogPort =
            FakeLiveProvidedCatalogPort(
                initialCatalog = fakeProvidedCatalogPort().snapshot.value.roster,
            )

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
                                liveCatalogPort,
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

        assignmentHolder =
            AssignmentStateHolder(
                observeProvidedMediaCatalog = settingsUseCases.assignments.observeProvidedMediaCatalog,
                errorHandler = errorHandler,
            )
        assignmentsDelegate =
            SettingsAssignmentsDelegate(settingsUseCases.assignments, errorHandler, assignmentHolder)

        byokState = ByokConfigureStateHolder()
        viewModel = createViewModel(assignmentHolder)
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

    private fun createViewModel(
        holder: AssignmentStateHolder,
        pickerUseCase: com.browntowndev.enclave.application.usecase.media.ObserveEnabledMediaPickerModelsUseCase =
            defaultMediaPickerUseCase(),
    ): ModelConfigurationViewModel =
        ModelConfigurationViewModel(
            assignmentsDelegate = assignmentsDelegate,
            settingsUseCases = settingsUseCases,
            settingsUiStateFactory = buildSettingsUiStateFactory(),
            observables =
                ModelConfigurationObservables(
                    downloadWork = ObserveDownloadWorkUseCase(FakeDownloadWorkObserverPort()),
                    mediaPicker = pickerUseCase,
                ),
            assignmentHolder = holder,
            byokState = byokState,
        )

    private fun defaultMediaPickerUseCase() =
        com.browntowndev.enclave.application.usecase.media.ObserveEnabledMediaPickerModelsUseCase(
            apiModelCatalogPort = mediaCatalogPort,
            mediaProviderRepository =
                com.browntowndev.enclave.core.testing
                    .FakeMediaProviderPort(),
            providedMediaEnabledModelsPort = mediaEnabledModelsPort,
            byokFalMediaEnabledModelsPort =
                com.browntowndev.enclave.core.testing
                    .FakeByokFalMediaEnabledModelsPort(),
            backoff =
                com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff(
                    com.browntowndev.enclave.core.testing
                        .TestClock(),
                ),
        )

    /** Per-credential Fal catalog for ENC-1315 picker tests. */
    private fun mediaPickerUseCase(
        modelsByCredential: Map<String, List<DiscoveredApiModel>>,
        presets: List<com.browntowndev.enclave.domain.model.config.MediaProviderAsset>,
    ) = com.browntowndev.enclave.application.usecase.media.ObserveEnabledMediaPickerModelsUseCase(
        apiModelCatalogPort =
            FakeApiModelCatalogPort().apply {
                falPageHandler = { call -> ApiModelCatalogResult(modelsByCredential[call.credential].orEmpty()) }
            },
        mediaProviderRepository =
            com.browntowndev.enclave.core.testing
                .FakeMediaProviderPort(presets),
        providedMediaEnabledModelsPort = mediaEnabledModelsPort,
        byokFalMediaEnabledModelsPort =
            com.browntowndev.enclave.core.testing
                .FakeByokFalMediaEnabledModelsPort(),
        backoff =
            com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff(
                com.browntowndev.enclave.core.testing
                    .TestClock(),
            ),
    )

    private fun falPresetRow(
        id: String,
        modelId: String,
        alias: String,
    ) = com.browntowndev.enclave.domain.model.config.MediaProviderAsset(
        id = MediaProviderId(id),
        displayName = modelId,
        provider = com.browntowndev.enclave.domain.model.inference.ApiProvider.FAL,
        capability = com.browntowndev.enclave.domain.model.config.MediaCapability.IMAGE,
        modelName = modelId,
        credentialAlias = alias,
        tasks = setOf(MediaTask.TEXT_TO_IMAGE),
    )

    @Test
    fun `media role sheet lists enabled BYOK and Provided models without presets (ENC-1315)`() =
        runTest {
            val vaultAlias = "vaulted:fal-cred-1"
            val preset = falPresetRow("cosmos-preset", "nvidia/cosmos-tti", vaultAlias)
            val vm =
                createViewModel(
                    assignmentHolder,
                    mediaPickerUseCase(
                        modelsByCredential =
                            mapOf(
                                "" to
                                    listOf(
                                        DiscoveredApiModel(
                                            id = "fal-ai/flux/dev",
                                            name = "Flux Dev",
                                            isImageGenerationCapable = true,
                                            tasks = setOf(MediaTask.TEXT_TO_IMAGE),
                                        ),
                                    ),
                                vaultAlias to
                                    listOf(
                                        DiscoveredApiModel(
                                            id = "fal-ai/flux/schnell",
                                            name = "Flux Schnell",
                                            isImageGenerationCapable = true,
                                            tasks = setOf(MediaTask.TEXT_TO_IMAGE),
                                        ),
                                    ),
                            ),
                        presets = listOf(preset),
                    ),
                )
            var latest: SettingsUiState? = null
            val collectJob = launch { vm.uiState.collect { latest = it } }
            vm.onShowAssignmentDialog(true, ModelType.IMAGE_GENERATION)
            advanceUntilIdle()

            val pickerAssets = latest?.assignments?.mediaPickerAssets.orEmpty()
            assertTrue(
                pickerAssets.any { it.modelName == "fal-ai/flux/schnell" && it.credentialAlias == vaultAlias },
                pickerAssets.toString(),
            )
            assertTrue(pickerAssets.any { it.modelName == "fal-ai/flux/dev" && it.credentialAlias.isBlank() }, pickerAssets.toString())
            collectJob.cancel()
        }

    @Test
    fun `assigning a no-preset BYOK picker model materializes a row and sets the default (ENC-1315)`() =
        runTest {
            val vaultAlias = "vaulted:fal-cred-1"
            val vm =
                createViewModel(
                    assignmentHolder,
                    mediaPickerUseCase(emptyMap(), presets = listOf(falPresetRow("cosmos-preset", "nvidia/cosmos-tti", vaultAlias))),
                )
            vm.onShowAssignmentDialog(true, ModelType.IMAGE_GENERATION)
            val syntheticId = mediaPickerRowId("BYOK_FAL:$vaultAlias:fal-ai/flux/schnell")

            vm.onSetDefaultModel(ModelType.IMAGE_GENERATION, DefaultModelTarget.Media(MediaProviderId(syntheticId)))
            advanceUntilIdle()

            assertEquals(1, saveMediaProviderUseCase.calls.size)
            val saved = saveMediaProviderUseCase.calls.single().first
            assertEquals(vaultAlias, saved.credentialAlias)
            assertEquals("fal-ai/flux/schnell", saved.modelName)
            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        ModelType.IMAGE_GENERATION,
                        DefaultModelTarget.Media(saved.id),
                    ),
                ),
                setDefaultModelCalls,
            )
            assertFalse(assignmentHolder.assignmentsState.value.isOpen)
        }

    @Test
    fun `onShowAssignmentDialog updates holder state`() =
        runTest {
            viewModel.onShowAssignmentDialog(true, ModelType.IMAGE_GENERATION)

            assertEquals(
                AssignmentDialogTransientState(isOpen = true, editingSlot = ModelType.IMAGE_GENERATION),
                assignmentHolder.assignmentsState.value,
            )
        }

    @Test
    fun `onSetDefaultModel sets default and closes dialog`() =
        runTest {
            viewModel.onShowAssignmentDialog(true, ModelType.IMAGE_GENERATION)

            viewModel.onSetDefaultModel(
                ModelType.IMAGE_GENERATION,
                DefaultModelTarget.Media(MediaProviderId("media-1")),
            )
            advanceUntilIdle()

            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        ModelType.IMAGE_GENERATION,
                        DefaultModelTarget.Media(MediaProviderId("media-1")),
                    ),
                ),
                setDefaultModelCalls,
            )
            assertEquals(AssignmentDialogTransientState(), assignmentHolder.assignmentsState.value)
        }

    @Test
    fun `onSetDefaultModel persists Provided TTS target through the sheet path (ENC-1311)`() =
        runTest {
            viewModel.onShowAssignmentDialog(true, ModelType.TTS)

            viewModel.onSetDefaultModel(
                ModelType.TTS,
                DefaultModelTarget.Tts(
                    com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset.ID,
                ),
            )
            advanceUntilIdle()

            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        ModelType.TTS,
                        DefaultModelTarget.Tts(
                            com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset.ID,
                        ),
                    ),
                ),
                setDefaultModelCalls,
            )
            assertEquals(AssignmentDialogTransientState(), assignmentHolder.assignmentsState.value)
            assertNull(assignmentHolder.assignmentsState.value.errorMessage)
        }

    @Test
    fun `holder reset restores assignmentsState default`() =
        runTest {
            assignmentHolder.assignmentsState.value =
                AssignmentDialogTransientState(isOpen = true, editingSlot = ModelType.MAIN)

            assignmentHolder.reset()

            assertEquals(AssignmentDialogTransientState(), assignmentHolder.assignmentsState.value)
        }

    @Test
    fun `localModelsSheet contains real local assets`() =
        runTest {
            localModelAssetsStateFlow.value = listOf(liteRtAsset())
            advanceUntilIdle()

            assertTrue(
                viewModel.uiState.value.localModelsSheet.models
                    .any { it.metadataId == "gemma" },
            )
        }

    @Test
    fun `toggling a model off seeds the baseline and updates enabled count`() =
        runTest {
            viewModel.enabledModelToggleHandlers.onToggleEnabledModel(modelId = "openai/gpt-5", enabled = false)
            advanceUntilIdle()

            val section = viewModel.uiState.value.enabledModels
            // Headline spans Provided (5 of 6 after toggle) + the one
            // unseeded-enabled OpenRouter BYOK row + 2 unseeded media rows (ENC-1158).
            assertEquals(8, section.enabledCount)
            assertEquals(9, section.totalCount)
            assertTrue(
                section.cloud.models
                    .single { it.id == "openai/gpt-5" }
                    .isEnabled
                    .not(),
            )
            assertTrue(
                section.cloud.models
                    .single { it.id == "anthropic/claude-sonnet-4.5" }
                    .isEnabled,
            )
        }

    @Test
    fun `disabling an assigned model surfaces blocked message and keeps it enabled`() =
        runTest {
            seedBlockedGpt5Assignment()

            val section = viewModel.uiState.value.enabledModels
            assertTrue(
                section.cloud.models
                    .single { it.id == "openai/gpt-5" }
                    .isEnabled,
            )
            assertTrue(
                (section.blockedMessage as? EnabledModelsBlockedReason.ToggleBlocked)?.message?.contains("Default") == true,
                "was ${section.blockedMessage}",
            )
        }

    @Test
    fun `toggle storage failure surfaces through the error handler and leaves state unchanged`() =
        runTest {
            enabledModelsPort.failure = RuntimeException("storage boom")

            viewModel.enabledModelToggleHandlers.onToggleEnabledModel(modelId = "openai/gpt-5", enabled = false)
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("settings.enabledModels.toggle", request.operationName)
            assertEquals("Failed to update enabled model", request.userMessage)
            val section = viewModel.uiState.value.enabledModels
            assertEquals(9, section.enabledCount)
            assertTrue(
                section.cloud.models
                    .single { it.id == "openai/gpt-5" }
                    .isEnabled,
            )
            assertEquals(null, section.blockedMessage)
        }

    private fun TestScope.seedBlockedGpt5Assignment() {
        enabledModelsPort.seed(
            EnabledModelsState(
                enabledModelIds = setOf("openai/gpt-5"),
                isSeeded = true,
            ),
        )
        enabledModelsDefaultPort.emitDefaults(
            listOf(
                DefaultModelAssignment(
                    modelType = ModelType.DEFAULT,
                    source = ModelSource.PROVIDED,
                    providedModelId = "openai/gpt-5",
                ),
            ),
        )
        advanceUntilIdle()
        viewModel.enabledModelToggleHandlers.onToggleEnabledModel(modelId = "openai/gpt-5", enabled = false)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.enabledModels.blockedMessage != null)
    }

    @Test
    fun `blocked message clears when the enabled models page is entered`() =
        runTest {
            seedBlockedGpt5Assignment()

            viewModel.enabledModelsHandlers.onEnabledModelsEntered()
            advanceUntilIdle()

            assertEquals(null, viewModel.uiState.value.enabledModels.blockedMessage)
        }

    @Test
    fun `source tab change updates enabled models source tab`() =
        runTest {
            viewModel.enabledModelsHandlers.onEnabledModelsSourceTabChange(EnabledModelsSourceTabUi.BYOK)
            advanceUntilIdle()

            assertEquals(EnabledModelsSourceTabUi.BYOK, viewModel.uiState.value.enabledModels.sourceTab)
        }

    @Test
    fun `media toggle disables model and keeps other media model enabled`() =
        runTest {
            advanceUntilIdle()
            val before = viewModel.uiState.value.enabledModels
            assertEquals(2, before.media.rows.totalCount)
            assertEquals(2, before.media.rows.enabledCount)
            assertEquals(EnabledModelsCatalogStatusUi.LOADED, before.media.catalogStatus)

            viewModel.enabledModelToggleHandlers.onToggleProvidedMediaModelEnabled(
                modelId = "fal-ai/flux/schnell",
                enabled = false,
            )
            advanceUntilIdle()

            val after = viewModel.uiState.value.enabledModels
            assertEquals(1, after.media.rows.enabledCount)
            assertFalse(
                after.media.rows.models
                    .single { it.id == "fal-ai/flux/schnell" }
                    .isEnabled,
            )
            assertTrue(
                after.media.rows.models
                    .single { it.id == "fal-ai/flux/dev" }
                    .isEnabled,
            )
        }

    // ENC-1459: the BYOK and Local tabs had no ViewModel-level toggle
    // coverage (Cloud and Media did), so a dead handler on either tab
    // would ship unnoticed. These pin disable-persists + re-enable for
    // both kinds through the real handlers and use cases.
    @Test
    fun `byok toggle disables the OpenRouter config and re-enables it`() =
        runTest {
            advanceUntilIdle()
            val before = viewModel.uiState.value.enabledModels.byok
            val row = before.models.single { it.id == "cfg-4" }
            assertTrue(row.isEnabled)

            viewModel.enabledModelToggleHandlers.onToggleByokModelEnabled(configId = "cfg-4", enabled = false)
            advanceUntilIdle()

            val afterDisable = viewModel.uiState.value.enabledModels.byok
            assertFalse(afterDisable.models.single { it.id == "cfg-4" }.isEnabled)
            assertEquals(0, afterDisable.enabledCount)

            viewModel.enabledModelToggleHandlers.onToggleByokModelEnabled(configId = "cfg-4", enabled = true)
            advanceUntilIdle()

            val afterEnable = viewModel.uiState.value.enabledModels.byok
            assertTrue(afterEnable.models.single { it.id == "cfg-4" }.isEnabled)
        }

    @Test
    fun `local toggle disables the local config and re-enables it`() =
        runTest {
            localModelAssetsStateFlow.value = listOf(liteRtAsset())
            advanceUntilIdle()
            val before = viewModel.uiState.value.enabledModels.local
            assertTrue(before.models.single { it.id == "cfg-1" }.isEnabled)

            viewModel.enabledModelToggleHandlers.onToggleLocalModelEnabled(configId = "cfg-1", enabled = false)
            advanceUntilIdle()

            val afterDisable = viewModel.uiState.value.enabledModels.local
            assertFalse(afterDisable.models.single { it.id == "cfg-1" }.isEnabled)
            assertEquals(0, afterDisable.enabledCount)

            viewModel.enabledModelToggleHandlers.onToggleLocalModelEnabled(configId = "cfg-1", enabled = true)
            advanceUntilIdle()

            val afterEnable = viewModel.uiState.value.enabledModels.local
            assertTrue(afterEnable.models.single { it.id == "cfg-1" }.isEnabled)
        }

    @Test
    fun `disabling an assigned local config surfaces blocked message and keeps it enabled`() =
        runTest {
            localModelAssetsStateFlow.value = listOf(liteRtAsset())
            enabledModelsDefaultPort.emitDefaults(
                listOf(
                    DefaultModelAssignment(
                        modelType = ModelType.DEFAULT,
                        apiConfigId = null,
                        localConfigId = LocalModelConfigurationId("cfg-1"),
                    ),
                ),
            )
            advanceUntilIdle()

            viewModel.enabledModelToggleHandlers.onToggleLocalModelEnabled(configId = "cfg-1", enabled = false)
            advanceUntilIdle()

            val section = viewModel.uiState.value.enabledModels
            assertTrue(section.local.models.single { it.id == "cfg-1" }.isEnabled)
            assertTrue(
                (section.blockedMessage as? EnabledModelsBlockedReason.ToggleBlocked)?.message?.contains("Default") == true,
                "was ${section.blockedMessage}",
            )
        }

    @Test
    fun `media catalog failure shows failed status and retry reloads`() =
        runTest {
            advanceUntilIdle()
            mediaCatalogPort.fetchModelsFailure =
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogException(
                    errorCode = com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.NETWORK_ERROR,
                    message = "offline",
                )

            viewModel.enabledMediaSearchHandlers.onRetryProvidedMediaCatalog()
            advanceUntilIdle()

            assertEquals(
                EnabledModelsCatalogStatusUi.FAILED,
                viewModel.uiState.value.enabledModels.media.catalogStatus,
            )

            mediaCatalogPort.fetchModelsFailure = null
            viewModel.enabledMediaSearchHandlers.onRetryProvidedMediaCatalog()
            advanceUntilIdle()

            assertEquals(
                EnabledModelsCatalogStatusUi.LOADED,
                viewModel.uiState.value.enabledModels.media.catalogStatus,
            )
            assertEquals(2, viewModel.uiState.value.enabledModels.media.rows.totalCount)
        }

    @Test
    fun `blocked message clears on successful toggle`() =
        runTest {
            seedBlockedGpt5Assignment()

            viewModel.enabledModelToggleHandlers.onToggleEnabledModel(modelId = "anthropic/claude-sonnet-4.5", enabled = true)
            advanceUntilIdle()

            val section = viewModel.uiState.value.enabledModels
            assertEquals(null, section.blockedMessage)
            assertTrue(
                section.cloud.models
                    .single { it.id == "anthropic/claude-sonnet-4.5" }
                    .isEnabled,
            )
        }

    @Test
    fun `blocked message clears on search query change`() =
        runTest {
            seedBlockedGpt5Assignment()

            viewModel.enabledModelsHandlers.onEnabledModelsSearchQueryChange(query = "deepseek")
            advanceUntilIdle()

            assertEquals(null, viewModel.uiState.value.enabledModels.blockedMessage)
        }

    @Test
    fun `blocked message clears on lab change`() =
        runTest {
            seedBlockedGpt5Assignment()

            val labs = viewModel.uiState.value.enabledModels.labs
            viewModel.enabledModelsHandlers.onEnabledModelsLabToggle(labs = labs, lab = "openai")
            advanceUntilIdle()

            assertEquals(null, viewModel.uiState.value.enabledModels.blockedMessage)
        }

    @Test
    fun `lab toggle from null selects all except the toggled lab`() =
        runTest {
            val labs = viewModel.uiState.value.enabledModels.labs
            assertTrue(labs.isNotEmpty())
            assertEquals(labs.toSet(), viewModel.uiState.value.enabledModels.selectedLabs)

            viewModel.enabledModelsHandlers.onEnabledModelsLabToggle(labs = labs, lab = labs.first())
            advanceUntilIdle()

            assertEquals(labs.toSet() - labs.first(), viewModel.uiState.value.enabledModels.selectedLabs)
        }

    @Test
    fun `select all labs sets full set and clears to empty`() =
        runTest {
            val labs = viewModel.uiState.value.enabledModels.labs

            viewModel.enabledModelsHandlers.onEnabledModelsSelectAllLabs(labs = labs, selectAll = false)
            advanceUntilIdle()
            assertEquals(emptySet<String>(), viewModel.uiState.value.enabledModels.selectedLabs)
            assertTrue(
                viewModel.uiState.value.enabledModels.cloud.models
                    .isEmpty(),
            )

            viewModel.enabledModelsHandlers.onEnabledModelsSelectAllLabs(labs = labs, selectAll = true)
            advanceUntilIdle()
            assertEquals(labs.toSet(), viewModel.uiState.value.enabledModels.selectedLabs)
        }

    @Test
    fun `blocked message clears on sort selection`() =
        runTest {
            seedBlockedGpt5Assignment()

            viewModel.enabledModelsHandlers.onEnabledModelsSortSelection(
                EnabledModelsSortOptionUi.PRICE_ASCENDING,
            )
            advanceUntilIdle()

            assertEquals(null, viewModel.uiState.value.enabledModels.blockedMessage)
        }

    @Test
    fun `sort selection sets the option`() =
        runTest {
            viewModel.enabledModelsHandlers.onEnabledModelsSortSelection(
                EnabledModelsSortOptionUi.CONTEXT_DESCENDING,
            )
            advanceUntilIdle()

            val section = viewModel.uiState.value.enabledModels
            assertEquals(EnabledModelsSortOptionUi.CONTEXT_DESCENDING, section.sortOption)
        }

    @Test
    fun `sort selection replaces the previous option`() =
        runTest {
            viewModel.enabledModelsHandlers.onEnabledModelsSortSelection(
                EnabledModelsSortOptionUi.NAME_DESCENDING,
            )
            advanceUntilIdle()
            assertEquals(
                EnabledModelsSortOptionUi.NAME_DESCENDING,
                viewModel.uiState.value.enabledModels.sortOption,
            )

            viewModel.enabledModelsHandlers.onEnabledModelsSortSelection(
                EnabledModelsSortOptionUi.PRICE_ASCENDING,
            )
            advanceUntilIdle()
            assertEquals(
                EnabledModelsSortOptionUi.PRICE_ASCENDING,
                viewModel.uiState.value.enabledModels.sortOption,
            )
        }

    @Test
    fun `available only change updates ui state`() =
        runTest {
            viewModel.enabledModelsHandlers.onEnabledModelsAvailableOnlyChange(true)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.enabledModels.availableOnly)
        }

    @Test
    fun `enabled only change updates ui state`() =
        runTest {
            viewModel.enabledModelsHandlers.onEnabledModelsEnabledOnlyChange(true)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.enabledModels.enabledOnly)

            viewModel.enabledModelsHandlers.onEnabledModelsEnabledOnlyChange(false)
            advanceUntilIdle()

            assertTrue(!viewModel.uiState.value.enabledModels.enabledOnly)
        }

    @Test
    fun `blank model id toggle shows invalid model message`() =
        runTest {
            viewModel.enabledModelToggleHandlers.onToggleEnabledModel(modelId = "", enabled = true)
            advanceUntilIdle()

            assertEquals(
                EnabledModelsBlockedReason.ToggleBlocked("Could not update this model."),
                viewModel.uiState.value.enabledModels.blockedMessage,
            )
        }

    @Test
    fun `search query filters enabled models by name`() =
        runTest {
            viewModel.enabledModelsHandlers.onEnabledModelsSearchQueryChange(query = "deepseek")
            advanceUntilIdle()

            val section = viewModel.uiState.value.enabledModels
            assertEquals(listOf("deepseek/deepseek-chat-v3.1"), section.cloud.models.map { it.id })
            assertEquals(9, section.enabledCount)
        }

    @Test
    fun `refresh catalog handler force-refreshes the live catalog`() =
        runTest {
            val refreshCallsBefore = liveCatalogPort.refreshCalls

            viewModel.enabledModelsHandlers.onRefreshEnabledModelsCatalog()
            advanceUntilIdle()

            assertEquals(refreshCallsBefore + 1, liveCatalogPort.refreshCalls)
            assertTrue(liveCatalogPort.lastForceRefresh)
            assertEquals(null, viewModel.uiState.value.enabledModels.blockedMessage)
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun `failed refresh outcome shows the refresh failure message`() =
        runTest {
            // Production never throws on a transport failure; it returns a
            // failure outcome and keeps the Loaded catalog (ENC-1075 R2-7).
            liveCatalogPort.nextRefreshSucceeds = false

            viewModel.enabledModelsHandlers.onRefreshEnabledModelsCatalog()
            advanceUntilIdle()

            assertEquals(
                EnabledModelsBlockedReason.RefreshFailed,
                viewModel.uiState.value.enabledModels.blockedMessage,
            )
            assertEquals(
                ENABLED_MODELS_REFRESH_FAILED_MESSAGE,
                viewModel.uiState.value.enabledModels.blockedMessage
                    ?.displayText,
            )
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun `successful refresh clears an earlier refresh failure`() =
        runTest {
            liveCatalogPort.nextRefreshSucceeds = false
            viewModel.enabledModelsHandlers.onRefreshEnabledModelsCatalog()
            advanceUntilIdle()
            assertEquals(
                EnabledModelsBlockedReason.RefreshFailed,
                viewModel.uiState.value.enabledModels.blockedMessage,
            )

            liveCatalogPort.nextRefreshSucceeds = true
            viewModel.enabledModelsHandlers.onRefreshEnabledModelsCatalog()
            advanceUntilIdle()

            assertEquals(null, viewModel.uiState.value.enabledModels.blockedMessage)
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
