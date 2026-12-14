package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.theme.ObserveThemePreferencesUseCase
import com.browntowndev.enclave.application.theme.SetThemeFamilyUseCase
import com.browntowndev.enclave.application.usecase.byok.*
import com.browntowndev.enclave.application.usecase.media.*
import com.browntowndev.enclave.application.usecase.modelconfig.*
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.settings.*
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.theme.FakeThemePreferencesPort
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.feature.settings.usage.UsageSpendUiMapper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
class SettingsViewModelEventTest {
    private lateinit var viewModel: SettingsViewModel
    private val memoriesRepository =
        com.browntowndev.enclave.core.testing
            .FakeMemoriesPort()
    private val errorHandler = FakeViewModelErrorHandler()

    private val localModelAssetUiMapper = LocalModelAssetUiMapper()
    private val apiModelAssetUiMapper = ApiModelAssetUiMapper()
    private val ttsProviderAssetUiMapper = TtsProviderAssetUiMapper()
    private val mediaProviderAssetUiMapper = MediaProviderAssetUiMapper()
    private val reassignmentOptionUiMapper = ReassignmentOptionUiMapper()
    private val applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase()

    @BeforeEach
    fun setup() {
        val settingsUseCases =
            FakeSettingsUseCases(
                preferences =
                    FakeSettingsPreferencesUseCases(
                        getSettings = FakeGetSettingsUseCase(),
                    ),
                localModels =
                    FakeSettingsLocalModelUseCases(
                        getLocalModelAssets = FakeGetLocalModelAssetsUseCase(),
                        getModelPacksForSettings = FakeGetModelPacksForSettingsUseCase(),
                        observeActiveUtilityModels = FakeObserveActiveUtilityModelsUseCase(),
                    ),
                apiProviders =
                    FakeSettingsApiProviderUseCases(
                        getApiModelAssets = FakeGetApiModelAssetsUseCase(),
                    ),
                assignments =
                    FakeSettingsAssignmentUseCases(
                        getDefaultModels = FakeGetDefaultModelsUseCase(),
                    ),
                tts =
                    FakeSettingsTtsUseCases(
                        getTtsProviders = FakeGetTtsProvidersUseCase(),
                    ),
                liveVoice =
                    FakeSettingsLiveVoiceUseCases(
                        getLiveVoiceProviders = FakeGetLiveVoiceProvidersUseCase(),
                    ),
                media =
                    FakeSettingsMediaUseCases(
                        getMediaProviders = FakeGetMediaProvidersUseCase(),
                    ),
                auth =
                    FakeSettingsAuthUseCases(
                        getAuthState = FakeGetAuthStateUseCase(),
                    ),
                memories = FakeSettingsMemoriesUseCases(memoriesRepository),
            )

        val embeddingProgressPort =
            com.browntowndev.enclave.core.testing
                .FakeEmbeddingProgressPort()

        val deletionHelper = SettingsDeletionHelper(settingsUseCases.deletion, reassignmentOptionUiMapper, errorHandler)
        val detectVaultReconciliationStateUseCase = FakeDetectVaultReconciliationStateUseCase()
        val adoptCloudVaultUseCase = FakeAdoptCloudVaultUseCase()
        val bootstrapCloudVaultFromLocalUseCase = FakeBootstrapCloudVaultFromLocalUseCase()
        val createVaultUseCase = FakeCreateVaultUseCase()
        val cryptoManager =
            com.browntowndev.enclave.core.testing
                .FakeCryptoManagerPort()
        val vaultMetadataPort =
            com.browntowndev.enclave.core.testing
                .FakeVaultMetadataPort()
        val cloudSyncPort =
            com.browntowndev.enclave.core.testing
                .FakeCloudSyncPort()
        val generalDelegate =
            SettingsGeneralDelegate(
                settingsUseCases.preferences,
                settingsUseCases.auth,
                errorHandler,
                detectVaultReconciliationStateUseCase,
                adoptCloudVaultUseCase,
                bootstrapCloudVaultFromLocalUseCase,
                createVaultUseCase,
                FakeUnlockVaultFromStoredMetadataUseCase(),
                FakeStartCloudSyncListeningUseCase(),
                com.browntowndev.enclave.application.usecase.security
                    .VaultCryptoUseCase(cryptoManager),
                com.browntowndev.enclave.application.usecase.security
                    .VaultMetadataUseCase(vaultMetadataPort),
                com.browntowndev.enclave.application.usecase.sync
                    .CloudSyncControlUseCase(cloudSyncPort),
            )
        val memoriesDelegate = SettingsMemoriesDelegate(settingsUseCases.preferences, settingsUseCases.memories, errorHandler)
        val localModelsDelegate =
            SettingsLocalModelsDelegate(settingsUseCases.localModels, deletionHelper, errorHandler)
        val apiProvidersDelegate =
            createSettingsApiProvidersDelegate(
                apiProviderUseCases = settingsUseCases.apiProviders,
                ttsUseCases = settingsUseCases.tts,
                liveVoiceUseCases = settingsUseCases.liveVoice,
                mediaUseCases = settingsUseCases.media,
                deletionHelper = deletionHelper,
                apiModelAssetUiMapper = apiModelAssetUiMapper,
                errorHandler = errorHandler,
            )
        val searchDelegate =
            SettingsSearchDelegate(
                settingsUseCases.preferences,
                com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase(
                    com.browntowndev.enclave.core.testing
                        .FakeCloudSyncPort(),
                ),
                errorHandler,
            )
        val cacDelegate =
            SettingsCacDelegate(
                settingsUseCases.preferences,
                com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase(
                    com.browntowndev.enclave.core.testing
                        .FakeCloudSyncPort(),
                ),
                com.browntowndev.enclave.application.usecase.cac.TestCacConnectionUseCase(
                    com.browntowndev.enclave.core.testing
                        .FakeSettingsPort(),
                    com.browntowndev.enclave.core.testing
                        .FakeCacCredentialPort(),
                    com.browntowndev.enclave.core.testing
                        .FakeCacConnectionTesterPort(),
                ),
                errorHandler,
            )
        val assignmentsDelegate = SettingsAssignmentsDelegate(settingsUseCases.assignments, errorHandler)

        val dataControlsDelegate = SettingsDataControlsDelegate(settingsUseCases.dataControls, settingsUseCases.preferences, errorHandler)

        viewModel =
            SettingsViewModel(
                settingsUseCases = settingsUseCases,
                settingsUiStateFactory =
                    buildSettingsUiStateFactory(
                        localModelAssetUiMapper,
                        apiModelAssetUiMapper,
                        ttsProviderAssetUiMapper,
                        mediaProviderAssetUiMapper,
                        ApiDiscoveryUiFilter(),
                        applyApiModelMetadataDefaultsUseCase,
                        UsageSpendUiMapper(),
                    ),
                observeEntitlementStateUseCase = ObserveEntitlementStateUseCase(FakeEntitlementPort()),
                observeUsageSpendSummaryUseCase = testUsageSpendSummaryUseCase(),
                generalDelegate = generalDelegate,
                memoriesDelegate = memoriesDelegate,
                dataControlsDelegate = dataControlsDelegate,
                localModelsDelegate = localModelsDelegate,
                apiProvidersDelegate = apiProvidersDelegate,
                searchDelegate = searchDelegate,
                cacDelegate = cacDelegate,
                assignmentsDelegate = assignmentsDelegate,
                deletionHelper = deletionHelper,
                errorHandler = errorHandler,
                observeEmbeddingProgress =
                    com.browntowndev.enclave.application.usecase.settings.ObserveEmbeddingProgressUseCase(
                        embeddingProgressPort,
                    ),
                observeDownloadWorkUseCase =
                    com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase(
                        com.browntowndev.enclave.core.testing.download
                            .FakeDownloadWorkObserverPort(),
                    ),
                observeThemePreferencesUseCase = ObserveThemePreferencesUseCase(FakeThemePreferencesPort()),
                setThemeFamilyUseCase = SetThemeFamilyUseCase(FakeThemePreferencesPort()),
            )
        subscribeToAllStates()
    }

    // ENC-880: public states are WhileSubscribed; mirror the UI sub-trees by collecting
    // every state so synchronous .value reads stay warm in tests.
    private var stateCollectionScope: CoroutineScope? = null

    private fun subscribeToAllStates() {
        val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        stateCollectionScope = scope
        scope.launch { viewModel.uiState.collect { } }
        scope.launch { viewModel.customizationState.collect { } }
        scope.launch { viewModel.dataControlsState.collect { } }
        scope.launch { viewModel.memoriesState.collect { } }
        scope.launch { viewModel.feedbackState.collect { } }
        scope.launch { viewModel.usageSpendState.collect { } }
        scope.launch { viewModel.localModelsSheetState.collect { } }
        scope.launch { viewModel.localModelEditorState.collect { } }
        scope.launch { viewModel.apiProvidersSheetState.collect { } }
        scope.launch { viewModel.apiProviderEditorState.collect { } }
        scope.launch { viewModel.searchEditorsState.collect { } }
        scope.launch { viewModel.ttsProvidersSheetState.collect { } }
        scope.launch { viewModel.ttsProviderEditorState.collect { } }
        scope.launch { viewModel.liveVoiceProvidersSheetState.collect { } }
        scope.launch { viewModel.liveVoiceProviderEditorState.collect { } }
        scope.launch { viewModel.mediaProvidersSheetState.collect { } }
        scope.launch { viewModel.mediaProviderEditorState.collect { } }
        scope.launch { viewModel.assignmentsState.collect { } }
        scope.launch { viewModel.deletionState.collect { } }
        scope.launch { viewModel.vaultReauthState.collect { } }
        scope.launch { viewModel.cacEditorState.collect { } }
        scope.launch { viewModel.currentApiKeyState.collect { } }
    }

    @AfterEach
    fun tearDown() {
        stateCollectionScope?.cancel()
    }

    @Test
    fun `onShowDataControlsSheet updates uiState`() =
        runTest {
            viewModel.onShowDataControlsSheet(true)
            runCurrent()
            assertTrue(viewModel.dataControlsState.value.isSheetOpen)

            viewModel.onShowDataControlsSheet(false)
            runCurrent()
            assertFalse(viewModel.dataControlsState.value.isSheetOpen)
        }

    @Test
    fun `onShowMemoriesSheet updates uiState`() =
        runTest {
            viewModel.onShowMemoriesSheet(true)
            runCurrent()
            assertTrue(viewModel.memoriesState.value.isSheetOpen)

            viewModel.onShowMemoriesSheet(false)
            runCurrent()
            assertFalse(viewModel.memoriesState.value.isSheetOpen)
        }

    @Test
    fun `onAddMemory updates memoriesState`() =
        runTest {
            viewModel.onAddMemory()
            runCurrent()

            val state = viewModel.memoriesState.value
            assertTrue(state.isEditing)
            assertEquals(MemoryCategoryUi.PREFERENCES, state.memoryDraft?.category)
        }

    @Test
    fun `onUpdateMemoryDraft updates draft in uiState`() =
        runTest {
            viewModel.onAddMemory()
            viewModel.onUpdateMemoryDraft("Test memory", MemoryCategoryUi.FACTS)
            runCurrent()

            val state = viewModel.memoriesState.value
            assertEquals("Test memory", state.memoryDraft?.text)
            assertEquals(MemoryCategoryUi.FACTS, state.memoryDraft?.category)
        }

    @Test
    fun `onSaveCustomization closes sheet`() =
        runTest {
            viewModel.onShowCustomizationSheet(true)
            runCurrent()
            assertTrue(viewModel.customizationState.value.isSheetOpen)

            viewModel.onSaveCustomization()
            runCurrent()
            assertFalse(viewModel.customizationState.value.isSheetOpen)
        }

    @Test
    fun `onTavilyApiKeyChange updates uiState`() =
        runTest {
            viewModel.onTavilyApiKeyChange("test-key")
            runCurrent()
            assertEquals("test-key", viewModel.searchEditorsState.value.searchSkill.currentTavilyApiKey)
            assertEquals("test-key", viewModel.searchEditorsState.value.searchSkill.currentTavilyApiKey)
        }

    @Test
    fun `onSearchEnabledChange updates uiState`() =
        runTest {
            viewModel.onSearchEnabledChange(true)
            runCurrent()
            assertTrue(viewModel.searchEditorsState.value.searchSkill.enabled)
        }

    @Test
    fun `onSaveMemory calls repository and updates state`() =
        runTest {
            viewModel.onAddMemory()
            viewModel.onUpdateMemoryDraft("Test memory", MemoryCategoryUi.FACTS)

            viewModel.onSaveMemory()
            runCurrent()

            val state = viewModel.memoriesState.value
            assertFalse(state.isEditing)
            assertEquals(null, state.memoryDraft)
        }

    @Test
    fun `onSearchProviderChange updates uiState`() =
        runTest {
            // Default provider is TAVILY; switching to EXA must be reflected.
            viewModel.onSearchProviderChange(SearchProviderUi.EXA)
            runCurrent()
            assertEquals(SearchProviderUi.EXA, viewModel.searchEditorsState.value.searchSkill.selectedProvider)
        }
}
