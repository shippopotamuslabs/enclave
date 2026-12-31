package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.usecase.byok.*
import com.browntowndev.enclave.application.usecase.media.*
import com.browntowndev.enclave.application.usecase.modelconfig.*
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.settings.*
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.feature.settings.usage.UsageSpendUiMapper
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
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
                        getAuthState =
                            FakeGetAuthStateUseCase().apply {
                                authState.value = AuthState.Authenticated(UserProfile("uid", null, null, null))
                            },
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
                com.browntowndev.enclave.application.usecase.security.VaultReconciler(
                    cryptoManager = cryptoManager,
                    cloudSyncPort = cloudSyncPort,
                    vaultMetadataPort = vaultMetadataPort,
                    detectVaultReconciliationStateUseCase = detectVaultReconciliationStateUseCase,
                    bootstrapCloudVaultFromLocalUseCase = bootstrapCloudVaultFromLocalUseCase,
                    unlockVaultFromStoredMetadataUseCase = FakeUnlockVaultFromStoredMetadataUseCase(),
                    createVaultUseCase = createVaultUseCase,
                    adoptCloudVaultUseCase = adoptCloudVaultUseCase,
                    startInitialSyncUseCase = FakeStartInitialSyncUseCase(),
                ),
                transientState = SettingsTransientStateHolder(),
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
                com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCaseImpl(
                    com.browntowndev.enclave.core.testing
                        .FakeByokVaultPort(),
                ),
                com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCaseImpl(
                    com.browntowndev.enclave.core.testing
                        .FakeByokVaultPort(),
                ),
            )
        val assignmentHolder =
            AssignmentStateHolder(
                observeProvidedMediaCatalog = settingsUseCases.assignments.observeProvidedMediaCatalog,
                errorHandler = errorHandler,
            )
        val assignmentsDelegate =
            SettingsAssignmentsDelegate(settingsUseCases.assignments, errorHandler, assignmentHolder)

        val dataControlsDelegate = SettingsDataControlsDelegate(settingsUseCases.dataControls, settingsUseCases.preferences, errorHandler)

        val byokState = ByokConfigureStateHolder()
        val ttsHolder = TtsConfigureStateHolder()
        val liveVoiceHolder = LiveVoiceConfigureStateHolder()
        val mediaHolder = MediaConfigureStateHolder()
        val localModelHolder = LocalModelConfigureStateHolder()
        val transientState = SettingsTransientStateHolder()
        val usageSpendDelegate = testUsageSpendDelegate()
        val observeEmbeddingProgress =
            com.browntowndev.enclave.application.usecase.settings.ObserveEmbeddingProgressUseCase(
                embeddingProgressPort,
            )
        val observeDownloadWorkUseCase =
            com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase(
                com.browntowndev.enclave.core.testing.download
                    .FakeDownloadWorkObserverPort(),
            )
        viewModel =
            SettingsViewModel(
                generalDelegate = generalDelegate,
                memoriesDelegate = memoriesDelegate,
                dataControlsDelegate = dataControlsDelegate,
                localModelsDelegate = localModelsDelegate,
                apiProvidersDelegate = apiProvidersDelegate,
                searchDelegate = searchDelegate,
                assignmentsDelegate = assignmentsDelegate,
                usageSpendDelegate = usageSpendDelegate,
                deletionHelper = deletionHelper,
                byokState = byokState,
                ttsHolder = ttsHolder,
                liveVoiceHolder = liveVoiceHolder,
                mediaHolder = mediaHolder,
                localModelHolder = localModelHolder,
                assignmentHolder = assignmentHolder,
                transientState = transientState,
                uiStateProvider =
                    SettingsUiStateProvider(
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
                        observeEmbeddingProgress = observeEmbeddingProgress,
                        observeDownloadWorkUseCase = observeDownloadWorkUseCase,
                        usageSpendDelegate = usageSpendDelegate,
                        byokState = byokState,
                        ttsHolder = ttsHolder,
                        liveVoiceHolder = liveVoiceHolder,
                        mediaHolder = mediaHolder,
                        localModelHolder = localModelHolder,
                        assignmentHolder = assignmentHolder,
                        transientState = transientState,
                    ),
            )
    }

    @Test
    fun `onShowDataControlsSheet updates uiState`() =
        runTest {
            subscribeSettingsUiState(viewModel)
            viewModel.onShowDataControlsSheet(true)
            runCurrent()
            assertTrue(viewModel.uiState.value.dataControls.isSheetOpen)

            viewModel.onShowDataControlsSheet(false)
            runCurrent()
            assertFalse(viewModel.uiState.value.dataControls.isSheetOpen)
        }

    @Test
    fun `onShowMemoriesSheet updates uiState`() =
        runTest {
            subscribeSettingsUiState(viewModel)
            viewModel.onShowMemoriesSheet(true)
            runCurrent()
            assertTrue(viewModel.uiState.value.memories.isSheetOpen)

            viewModel.onShowMemoriesSheet(false)
            runCurrent()
            assertFalse(viewModel.uiState.value.memories.isSheetOpen)
        }

    @Test
    fun `onAddMemory updates memoriesState`() =
        runTest {
            subscribeSettingsUiState(viewModel)
            viewModel.onAddMemory()
            runCurrent()

            val state = viewModel.uiState.value.memories
            assertTrue(state.isEditing)
            assertEquals(MemoryCategoryUi.PREFERENCES, state.memoryDraft?.category)
        }

    @Test
    fun `onUpdateMemoryDraft updates draft in uiState`() =
        runTest {
            subscribeSettingsUiState(viewModel)
            viewModel.onAddMemory()
            viewModel.onUpdateMemoryDraft("Test memory", MemoryCategoryUi.FACTS)
            runCurrent()

            val state = viewModel.uiState.value.memories
            assertEquals("Test memory", state.memoryDraft?.text)
            assertEquals(MemoryCategoryUi.FACTS, state.memoryDraft?.category)
        }

    @Test
    fun `onSaveCustomization closes sheet`() =
        runTest {
            subscribeSettingsUiState(viewModel)
            viewModel.onShowCustomizationSheet(true)
            runCurrent()
            assertTrue(viewModel.uiState.value.customization.isSheetOpen)

            viewModel.onSaveCustomization()
            runCurrent()
            assertFalse(viewModel.uiState.value.customization.isSheetOpen)
        }

    @Test
    fun `onTavilyApiKeyChange updates uiState`() =
        runTest {
            subscribeSettingsUiState(viewModel)
            viewModel.onTavilyApiKeyChange("test-key")
            runCurrent()
            assertEquals("test-key", viewModel.uiState.value.searchSkillEditor.currentTavilyApiKey)
            assertEquals("test-key", viewModel.uiState.value.searchSkillEditor.currentTavilyApiKey)
        }

    @Test
    fun `onSearchEnabledChange updates uiState`() =
        runTest {
            subscribeSettingsUiState(viewModel)
            viewModel.onSearchEnabledChange(true)
            runCurrent()
            assertTrue(viewModel.uiState.value.searchSkillEditor.enabled)
        }

    @Test
    fun `onSaveMemory calls repository and updates state`() =
        runTest {
            subscribeSettingsUiState(viewModel)
            viewModel.onAddMemory()
            viewModel.onUpdateMemoryDraft("Test memory", MemoryCategoryUi.FACTS)

            viewModel.onSaveMemory()
            runCurrent()

            val state = viewModel.uiState.value.memories
            assertFalse(state.isEditing)
            assertEquals(null, state.memoryDraft)
        }

    @Test
    fun `onSearchProviderChange updates uiState`() =
        runTest {
            subscribeSettingsUiState(viewModel)
            // Default provider is TAVILY; switching to EXA must be reflected.
            viewModel.onSearchProviderChange(SearchProviderUi.EXA)
            runCurrent()
            assertEquals(SearchProviderUi.EXA, viewModel.uiState.value.searchSkillEditor.selectedProvider)
        }
}
