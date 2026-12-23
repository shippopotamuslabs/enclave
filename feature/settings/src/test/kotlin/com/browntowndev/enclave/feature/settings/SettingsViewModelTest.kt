package com.browntowndev.enclave.feature.settings

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.theme.ObserveThemePreferencesUseCase
import com.browntowndev.enclave.application.theme.SetThemeFamilyUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ModelPackSettingsRow
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.settings.*
import com.browntowndev.enclave.application.usecase.settings.SettingsMemoriesUseCasesImpl
import com.browntowndev.enclave.application.usecase.telemetry.ObserveUsageSpendSummaryUseCase
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.core.testing.theme.FakeThemePreferencesPort
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.download.DownloadState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackMember
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.OptionalPackStatus
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsage
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.feature.settings.usage.UsageSpendUiMapper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val providedMonthlyUsageFake = FakeGetProvidedMonthlyUsageUseCase()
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

    private val getMediaProvidersUseCase = FakeGetMediaProvidersUseCase()
    private val saveMediaProviderUseCase = FakeSaveMediaProviderUseCase()
    private val deleteMediaProviderUseCase = FakeDeleteMediaProviderUseCase()

    private val loginWithGoogleUseCase = FakeLoginWithGoogleUseCase()
    private val logoutUseCase = FakeLogoutUseCase()
    private val getAuthStateUseCase = FakeGetAuthStateUseCase()
    private val entitlementPort = FakeEntitlementPort()
    private val themePreferencesPort = FakeThemePreferencesPort()

    @JvmField
    @RegisterExtension
    val uiStateSubscription = UiStateSubscriptionExtension()

    private val memoriesRepository =
        com.browntowndev.enclave.core.testing
            .FakeMemoriesPort()

    private val localModelAssetUiMapper = LocalModelAssetUiMapper()
    private val apiModelAssetUiMapper = ApiModelAssetUiMapper()
    private val ttsProviderAssetUiMapper = TtsProviderAssetUiMapper()
    private val mediaProviderAssetUiMapper = MediaProviderAssetUiMapper()
    private val reassignmentOptionUiMapper = ReassignmentOptionUiMapper()
    private val errorHandler = FakeViewModelErrorHandler()

    private val localModelAssetsStateFlow = MutableStateFlow<List<LocalModelAsset>>(emptyList())
    private val settingsFlow = MutableStateFlow(SettingsData())

    // ENC-27: recorded invocations replace MockK coVerify; the fakes record them (ENC-28).
    private val discoverModelsCalls get() = discoverApiModelsUseCase.calls
    private val saveTtsProviderCalls get() = saveTtsProviderUseCase.calls
    private val setDefaultModelCalls get() = setDefaultModelUseCase.calls
    private val clearDefaultModelCalls get() = clearDefaultModelUseCase.calls
    private val saveApiProviderDraftCalls get() = saveApiProviderDraftUseCase.calls
    private val executeDeletionCalls get() = executeModelDeletionWithReassignmentUseCase.calls
    private val saveLocalModelPresetCalls get() = saveLocalModelPresetUseCase.calls.map { it.first }
    private val insertMemoryCalls get() = memoriesRepository.insertCalls
    private val updateMemoryCalls get() = memoriesRepository.updateCalls
    private val deleteMemoryCalls get() = memoriesRepository.deleteCalls
    private val updateThemeCalls get() = updateThemeUseCase.calls
    private val updateHapticCalls get() = updateHapticResponseUseCase.calls
    private val updateBackgroundInferenceCalls get() = updateBackgroundInferenceEnabledUseCase.calls
    private val updateXSearchEnabledCalls get() = updateXSearchEnabledUseCase.calls
    private val saveXApiKeyCalls get() = saveXApiKeyUseCase.calls
    private val loginWithGoogleCallCount get() = loginWithGoogleUseCase.callCount
    private val logoutCallCount get() = logoutUseCase.callCount
    private val clearXApiKeyCallCount get() = clearXApiKeyUseCase.callCount

    private lateinit var viewModel: SettingsViewModel
    private lateinit var apiAssetsFlow: MutableStateFlow<List<ApiModelAsset>>
    private lateinit var createUnsubscribedViewModel: () -> SettingsViewModel

    @BeforeEach
    fun setup() {
        getSettingsUseCase.flow = settingsFlow
        getLocalModelAssetsUseCase.flow = localModelAssetsStateFlow
        val apiAssets =
            MockSettingsData.apiModels.map { uiAsset ->
                com.browntowndev.enclave.domain.model.config.ApiModelAsset(
                    credentials =
                        com.browntowndev.enclave.domain.model.config.ApiCredentials(
                            id = ApiCredentialsId(uiAsset.credentialsId),
                            displayName = uiAsset.displayName,
                            provider = uiAsset.provider.toDomain(),
                            baseUrl = uiAsset.baseUrl,
                            credentialAlias = uiAsset.credentialAlias,
                        ),
                    configurations =
                        uiAsset.configurations.map { config ->
                            com.browntowndev.enclave.domain.model.config.ApiModelConfiguration(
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

        val settingsUseCases =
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
                        fetchOpenRouterModelEndpoints = FakeFetchOpenRouterModelEndpointsUseCase(),
                    ),
                assignments =
                    SettingsAssignmentUseCasesImpl(
                        getDefaultModels = getDefaultModelsUseCase,
                        setDefaultModel = setDefaultModelUseCase,
                        clearDefaultModel = clearDefaultModelUseCase,
                        resolveAssignedModelSelection = resolveAssignedModelSelectionUseCase,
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
                        getAuthState = getAuthStateUseCase,
                    ),
                memories = SettingsMemoriesUseCasesImpl(memoriesRepository),
                dataControls = dataControlsUseCases,
            )

        val embeddingProgressPort =
            com.browntowndev.enclave.core.testing
                .FakeEmbeddingProgressPort()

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
                FakeStartInitialSyncUseCase(),
                com.browntowndev.enclave.application.usecase.security
                    .VaultCryptoUseCase(cryptoManager),
                com.browntowndev.enclave.application.usecase.security
                    .VaultMetadataUseCase(vaultMetadataPort),
                com.browntowndev.enclave.application.usecase.sync
                    .CloudSyncControlUseCase(cloudSyncPort),
            )
        val memoriesDelegate = SettingsMemoriesDelegate(settingsUseCases.preferences, settingsUseCases.memories, errorHandler)
        val dataControlsDelegate = SettingsDataControlsDelegate(settingsUseCases.dataControls, settingsUseCases.preferences, errorHandler)
        val deletionHelper = SettingsDeletionHelper(settingsUseCases.deletion, reassignmentOptionUiMapper, errorHandler)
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
                com.browntowndev.enclave.core.testing
                    .FakeLoggingPort(),
            )
        val assignmentsDelegate = SettingsAssignmentsDelegate(settingsUseCases.assignments, errorHandler)

        createUnsubscribedViewModel = {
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
                observeEntitlementStateUseCase = ObserveEntitlementStateUseCase(entitlementPort),
                observeUsageSpendSummaryUseCase = testUsageSpendSummaryUseCase(),
                usageSpendDelegate = testUsageSpendDelegate(providedMonthlyUsageFake),
                generalDelegate = generalDelegate,
                memoriesDelegate = memoriesDelegate,
                dataControlsDelegate = dataControlsDelegate,
                localModelsDelegate = localModelsDelegate,
                apiProvidersDelegate = apiProvidersDelegate,
                searchDelegate = searchDelegate,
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
                observeThemePreferencesUseCase = ObserveThemePreferencesUseCase(themePreferencesPort),
                setThemeFamilyUseCase = SetThemeFamilyUseCase(themePreferencesPort),
            )
        }
        viewModel = createUnsubscribedViewModel()
        uiStateSubscription.subscribe(viewModel)
    }

    @Test
    fun `opening usage sheet loads provided monthly split for signed in user`() =
        runTest {
            providedMonthlyUsageFake.result =
                ProvidedMonthlyUsageResult.Success(
                    ProvidedMonthlyUsage(
                        periodKey = "m_2026-12",
                        planKey = "freeAccess",
                        allowanceMicroUsd = 50_000_000,
                        settledTokensMicroUsd = 12_500_000,
                        settledComputeMicroUsd = 3_250_000,
                        reservedTokensMicroUsd = 0,
                        reservedComputeMicroUsd = 750_000,
                        periodEndMillis = 1_798_761_600_000,
                    ),
                )

            viewModel.onShowUsageSpendSheet(true)
            advanceUntilIdle()

            val section = viewModel.uiState.value.usageSpend.providedUsage
            assertTrue(section is ProvidedUsageSectionUi.Success, "was $section")
            section as ProvidedUsageSectionUi.Success
            assertEquals("freeAccess", section.planLabel)
            assertEquals("$50", section.allowanceLabel)
            assertEquals("$15.75", section.usedLabel)
            assertEquals("$33.5", section.remainingLabel)
            assertEquals("$12.5", section.tokensLabel)
            assertEquals("$3.25", section.computeLabel)
            assertEquals("$0.75", section.reservedLabel)
        }

    @Test
    fun `opening usage sheet while signed out leaves provided section hidden`() =
        runTest {
            providedMonthlyUsageFake.result = ProvidedMonthlyUsageResult.SignedOut

            viewModel.onShowUsageSpendSheet(true)
            advanceUntilIdle()

            assertEquals(
                ProvidedUsageSectionUi.Hidden,
                viewModel.uiState.value.usageSpend.providedUsage,
            )
        }

    @Test
    fun `opening usage sheet surfaces provided errors distinctly`() =
        runTest {
            providedMonthlyUsageFake.result = ProvidedMonthlyUsageResult.Unauthenticated

            viewModel.onShowUsageSpendSheet(true)
            advanceUntilIdle()

            assertEquals(
                ProvidedUsageSectionUi.Error("Sign-in expired"),
                viewModel.uiState.value.usageSpend.providedUsage,
            )
        }

    @Test
    fun `reopening usage sheet cancels in-flight fetch and clears prior result`() =
        runTest {
            providedMonthlyUsageFake.result =
                ProvidedMonthlyUsageResult.Success(
                    ProvidedMonthlyUsage(
                        periodKey = "m_2026-12",
                        planKey = "freeAccess",
                        allowanceMicroUsd = 50_000_000,
                        settledTokensMicroUsd = 12_500_000,
                        settledComputeMicroUsd = 3_250_000,
                        reservedTokensMicroUsd = 0,
                        reservedComputeMicroUsd = 750_000,
                        periodEndMillis = 1_798_761_600_000,
                    ),
                )
            viewModel.onShowUsageSpendSheet(true)
            advanceUntilIdle()
            assertTrue(
                viewModel.uiState.value.usageSpend.providedUsage is ProvidedUsageSectionUi.Success,
            )
            assertEquals(1, providedMonthlyUsageFake.invocationCount)

            // Reopen with a hanging fetch: the prior result clears to Loading.
            providedMonthlyUsageFake.hangUntilCancelled = true
            viewModel.onShowUsageSpendSheet(false)
            viewModel.onShowUsageSpendSheet(true)
            advanceUntilIdle()
            assertEquals(
                ProvidedUsageSectionUi.Loading,
                viewModel.uiState.value.usageSpend.providedUsage,
            )
            assertEquals(2, providedMonthlyUsageFake.invocationCount)

            // Reopen again: the hanging fetch is cancelled, still Loading.
            viewModel.onShowUsageSpendSheet(false)
            viewModel.onShowUsageSpendSheet(true)
            advanceUntilIdle()
            assertEquals(1, providedMonthlyUsageFake.cancellationCount)
            assertEquals(3, providedMonthlyUsageFake.invocationCount)
            assertEquals(
                ProvidedUsageSectionUi.Loading,
                viewModel.uiState.value.usageSpend.providedUsage,
            )

            // Final reopen completes and applies the fresh result.
            providedMonthlyUsageFake.hangUntilCancelled = false
            providedMonthlyUsageFake.result = ProvidedMonthlyUsageResult.SignedOut
            viewModel.onShowUsageSpendSheet(false)
            viewModel.onShowUsageSpendSheet(true)
            advanceUntilIdle()
            assertEquals(2, providedMonthlyUsageFake.cancellationCount)
            assertEquals(
                ProvidedUsageSectionUi.Hidden,
                viewModel.uiState.value.usageSpend.providedUsage,
            )
        }

    @Test
    fun `onLoginWithGoogle calls loginWithGoogle`() =
        runTest {
            loginWithGoogleUseCase.result = Result.success(UserProfile("uid", "Name", "email", null))

            viewModel.onLoginWithGoogle()
            advanceUntilIdle()

            assertEquals(1, loginWithGoogleCallCount)
            assertTrue(viewModel.uiState.value.vaultReauthSheet is VaultReauthSheetState.EnterPassword)
        }

    @Test
    fun `onLogout signs out and clears data`() =
        runTest {
            logoutUseCase.result = Result.success(Unit)

            viewModel.onLogout()
            advanceUntilIdle()

            assertEquals(1, logoutCallCount)
        }

    @Test
    fun `initial state is correct`() =
        runTest {
            assertEquals(AppThemeUi.SYSTEM, viewModel.uiState.value.home.theme)
            assertTrue(viewModel.uiState.value.home.hapticResponse)
        }

    @Test
    fun `theme family preference flows reactively into home state`() =
        runTest {
            viewModel.uiState.test {
                val initial = awaitItem()
                assertEquals(ThemeFamilyUi.Tonal, initial.home.themeFamily)

                viewModel.onThemeFamilyChange(ThemeFamilyUi.NeoBrutalist)

                val updated = awaitItem()
                assertEquals(ThemeFamilyUi.NeoBrutalist, updated.home.themeFamily)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `entitlement state flows into home subscription`() =
        runTest {
            entitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            runCurrent()
            assertEquals(SubscriptionUiState.NotSubscribed, viewModel.uiState.value.home.subscription)

            entitlementPort.setEntitlementState(EntitlementState.Entitled())
            runCurrent()
            assertEquals(SubscriptionUiState.Subscribed(expiryLabel = null), viewModel.uiState.value.home.subscription)

            entitlementPort.setEntitlementState(EntitlementState.Unknown)
            runCurrent()
            assertEquals(SubscriptionUiState.Error, viewModel.uiState.value.home.subscription)

            entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            runCurrent()
            assertEquals(SubscriptionUiState.Hidden, viewModel.uiState.value.home.subscription)
        }

    @Test
    fun `model assignments include unassigned TTS slot`() =
        runTest {
            val ttsAssignment =
                viewModel.uiState.value.assignments.assignments
                    .single { it.modelType == ModelTypeUi.TTS }

            assertEquals("Text-to-Speech", ttsAssignment.displayLabel)
            assertEquals("None Assigned", ttsAssignment.currentModelName)
        }

    @Test
    fun `onFetchTtsModels discovers models from TTS draft`() =
        runTest {
            discoverApiModelsUseCase.result =
                ApiModelDiscoveryResult(
                    models =
                        listOf(
                            DiscoveredApiModel(id = "gemini-2.5-flash-preview-tts"),
                            DiscoveredApiModel(id = "gemini-2.5-flash"),
                            DiscoveredApiModel(id = "gemini-3-pro-preview"),
                        ),
                    scope =
                        ApiModelDiscoveryScope(
                            provider = ApiProvider.GOOGLE,
                            baseUrl = "",
                            credentialAlias = null,
                        ),
                )

            viewModel.onStartCreateTtsProviderAsset()
            viewModel.onTtsAssetFieldChange(
                TtsProviderAssetUi(
                    displayName = "Google TTS",
                    provider = ApiProvider.GOOGLE.toAssignmentUi(),
                    voiceName = "Puck",
                ),
            )
            viewModel.onApiKeyChange("google-key")

            viewModel.onFetchTtsModels()
            advanceUntilIdle()

            assertEquals(1, discoverModelsCalls.size)
            assertEquals(ApiProvider.GOOGLE, discoverModelsCalls.single().provider)
            assertEquals("google-key", discoverModelsCalls.single().currentApiKey)
            assertEquals(null, discoverModelsCalls.single().credentialAlias)
            assertEquals(null, discoverModelsCalls.single().selectedModelId)
            assertEquals(
                listOf("gemini-2.5-flash-preview-tts"),
                viewModel.uiState.value.ttsProviderEditor.discovery.models
                    .map { it.modelId },
            )
        }

    @Test
    fun `onSaveTtsProvider sets default model when useAsDefault is true`() =
        runTest {
            val ttsId =
                com.browntowndev.enclave.domain.model.config
                    .TtsProviderId("new-tts-id")
            saveTtsProviderUseCase.result = Result.success(ttsId)

            viewModel.onStartCreateTtsProviderAsset()
            viewModel.onTtsAssetFieldChange(
                TtsProviderAssetUi(
                    displayName = "Google TTS",
                    provider = ApiProvider.GOOGLE.toAssignmentUi(),
                    voiceName = "Puck",
                    useAsDefault = true,
                ),
            )

            viewModel.onSaveTtsProvider(onSuccess = {})
            advanceUntilIdle()

            assertEquals(1, saveTtsProviderCalls.size)
            assertEquals("Google TTS", saveTtsProviderCalls.single().displayName)
            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        ModelType.TTS,
                        com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                            .Tts(ttsId),
                    ),
                ),
                setDefaultModelCalls,
            )
        }

    @Test
    fun `onTtsAssetFieldChange sets default immediately for existing provider`() =
        runTest {
            val ttsId =
                com.browntowndev.enclave.domain.model.config
                    .TtsProviderId("existing-tts-id")
            val existingAsset =
                TtsProviderAssetUi(
                    id = ttsId.value,
                    displayName = "Existing TTS",
                    useAsDefault = false,
                )

            viewModel.onSelectTtsProviderAsset(existingAsset)

            viewModel.onTtsAssetFieldChange(existingAsset.copy(useAsDefault = true))
            advanceUntilIdle()

            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        ModelType.TTS,
                        com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                            .Tts(ttsId),
                    ),
                ),
                setDefaultModelCalls,
            )
            assertEquals(
                true,
                viewModel.uiState.value.ttsProviderEditor.assetDraft
                    ?.useAsDefault,
            )
        }

    @Test
    fun `onTtsAssetFieldChange clears default immediately for existing provider`() =
        runTest {
            val ttsId =
                com.browntowndev.enclave.domain.model.config
                    .TtsProviderId("existing-tts-id")
            val existingAsset =
                TtsProviderAssetUi(
                    id = ttsId.value,
                    displayName = "Existing TTS",
                    useAsDefault = true,
                )

            viewModel.onSelectTtsProviderAsset(existingAsset)

            viewModel.onTtsAssetFieldChange(existingAsset.copy(useAsDefault = false))
            advanceUntilIdle()

            assertEquals(listOf(ModelType.TTS), clearDefaultModelCalls)
            assertEquals(
                false,
                viewModel.uiState.value.ttsProviderEditor.assetDraft
                    ?.useAsDefault,
            )
        }

    @Test
    fun `onXSearchEnabledChange updates state`() =
        runTest {
            viewModel.onXSearchEnabledChange(true)
            assertEquals(true, viewModel.uiState.value.xSearchEditor.enabled)
        }

    @Test
    fun `onXApiKeyChange updates current key`() =
        runTest {
            viewModel.onXApiKeyChange("new-x-key")
            assertEquals("new-x-key", viewModel.uiState.value.xSearchEditor.currentApiKey)
        }

    @Test
    fun `onClearXApiKey calls clear and resets state`() =
        runTest {
            viewModel.onXApiKeyChange("old-key")
            viewModel.onClearXApiKey()
            advanceUntilIdle()

            assertEquals(1, clearXApiKeyCallCount)
            assertEquals("", viewModel.uiState.value.xSearchEditor.currentApiKey)
        }

    @Test
    fun `onSaveXSearchSettings saves enabled status and api key`() =
        runTest {
            getAuthStateUseCase.authState.value =
                AuthState.Authenticated(UserProfile("uid", null, null, null))
            viewModel.onXSearchEnabledChange(true)
            viewModel.onXApiKeyChange("x-api-key")

            viewModel.onSaveXSearchSettings(onSuccess = {})
            advanceUntilIdle()

            assertEquals(listOf(true), updateXSearchEnabledCalls)
            assertEquals(listOf("vaulted:cred-server-1"), saveXApiKeyCalls)
            assertEquals("", viewModel.uiState.value.xSearchEditor.currentApiKey)
            assertEquals(false, viewModel.uiState.value.xSearchEditor.enabled)
        }

    @Test
    fun `onSaveSearchSettings signed-in with blank keys saves enabled web and X search`() =
        runTest {
            getAuthStateUseCase.authState.value =
                AuthState.Authenticated(UserProfile("uid", null, null, null))
            viewModel.onSearchEnabledChange(true)
            viewModel.onXSearchEnabledChange(true)

            var searchSaved = false
            var xSearchSaved = false
            viewModel.onSaveSearchSkillSettings(onSuccess = { searchSaved = true })
            viewModel.onSaveXSearchSettings(onSuccess = { xSearchSaved = true })
            advanceUntilIdle()

            assertTrue(searchSaved)
            assertTrue(xSearchSaved)
            assertEquals(listOf(true), updateSearchEnabledUseCase.calls)
            assertEquals(listOf(true), updateXSearchEnabledUseCase.calls)
        }

    @Test
    fun `onSaveMemory inserts new memory when id is empty`() =
        runTest {
            val draft = StoredMemory(id = "", text = "New memory", category = MemoryCategoryUi.PREFERENCES)

            viewModel.onAddMemory()
            viewModel.onUpdateMemoryDraft(draft.text, draft.category)
            viewModel.onSaveMemory()
            advanceUntilIdle()

            assertEquals(listOf(draft.category.toDomain() to draft.text), insertMemoryCalls)
            assertFalse(viewModel.uiState.value.memories.isEditing)
            assertEquals(null, viewModel.uiState.value.memories.memoryDraft)
        }

    @Test
    fun `onSaveMemory updates existing memory when id is not empty`() =
        runTest {
            val existingMemory = StoredMemory(id = "mem-1", text = "Old memory", category = MemoryCategoryUi.PREFERENCES)
            val updatedDraft = existingMemory.copy(text = "Updated memory")

            viewModel.onEditMemory(existingMemory)
            viewModel.onUpdateMemoryDraft(updatedDraft.text, updatedDraft.category)
            viewModel.onSaveMemory()
            advanceUntilIdle()

            assertEquals(listOf(Triple(updatedDraft.id, updatedDraft.text, updatedDraft.category.toDomain())), updateMemoryCalls)
            assertFalse(viewModel.uiState.value.memories.isEditing)
            assertEquals(null, viewModel.uiState.value.memories.memoryDraft)
        }

    @Test
    fun `onThemeChange updates preferences`() =
        runTest {
            viewModel.onThemeChange(AppThemeUi.DARK)
            advanceUntilIdle()
            assertEquals(listOf(AppTheme.DARK), updateThemeCalls)
        }

    @Test
    fun `onHapticResponseChange updates preferences`() =
        runTest {
            viewModel.onHapticResponseChange(false)
            advanceUntilIdle()
            assertEquals(listOf(false), updateHapticCalls)
        }

    @Test
    fun `onBackgroundInferenceChange updates preferences`() =
        runTest {
            viewModel.onBackgroundInferenceChange(true)
            advanceUntilIdle()
            assertEquals(listOf(true), updateBackgroundInferenceCalls)
        }

    @Test
    fun `onDeleteMemory calls repository`() =
        runTest {
            viewModel.onDeleteMemory("mem-1")
            advanceUntilIdle()
            assertEquals(listOf("mem-1"), deleteMemoryCalls)
        }

    @Test
    fun `onSaveLocalModelConfig calls use case`() =
        runTest {
            val asset = MockSettingsData.localModels.first()
            val config = LocalModelConfigUi(displayName = "Config 1")

            var successCalls = 0
            viewModel.onSelectLocalModelAsset(asset)
            viewModel.onSelectLocalModelConfig(config)
            viewModel.onSaveLocalModelConfig(onSuccess = { successCalls++ })
            advanceUntilIdle()

            assertEquals(listOf(LocalModelId(asset.metadataId)), saveLocalModelPresetCalls)
            assertEquals(1, successCalls)
        }

    @Test
    fun `configDraft preserved after sheet dismissed`() =
        runTest {
            val asset = MockSettingsData.localModels.first()
            val config = LocalModelConfigUi(localModelId = asset.metadataId, displayName = "My Preset")

            viewModel.onSelectLocalModelAsset(asset)
            viewModel.onSelectLocalModelConfig(config)
            viewModel.onShowModelConfigSheet(false)
            advanceUntilIdle()

            org.junit.jupiter.api.Assertions
                .assertNotNull(viewModel.uiState.value.localModelEditor.configDraft)
        }

    @Test
    fun `system preset configDraft is preserved after sheet dismissed`() =
        runTest {
            val asset = MockSettingsData.localModels.first()
            val config =
                LocalModelConfigUi(
                    localModelId = asset.metadataId,
                    displayName = "System Default",
                    isSystemPreset = true,
                )

            viewModel.onSelectLocalModelAsset(asset)
            viewModel.onSelectLocalModelConfig(config)
            viewModel.onShowModelConfigSheet(false)
            advanceUntilIdle()

            org.junit.jupiter.api.Assertions.assertTrue(
                viewModel.uiState.value.localModelEditor.configDraft
                    ?.isSystemPreset == true,
            )
        }

    @Test
    fun `config field values preserved after sheet dismissed`() =
        runTest {
            val asset = MockSettingsData.localModels.first()
            val config =
                LocalModelConfigUi(
                    localModelId = asset.metadataId,
                    displayName = "Creative",
                    temperature = 1.5,
                    contextWindow = "8192",
                    topK = "80",
                )

            viewModel.onSelectLocalModelAsset(asset)
            viewModel.onSelectLocalModelConfig(config)
            viewModel.onShowModelConfigSheet(false)
            advanceUntilIdle()

            val draft = viewModel.uiState.value.localModelEditor.configDraft
            org.junit.jupiter.api.Assertions
                .assertEquals("Creative", draft?.displayName)
            org.junit.jupiter.api.Assertions
                .assertEquals(1.5, draft?.temperature)
            org.junit.jupiter.api.Assertions
                .assertEquals("8192", draft?.contextWindow)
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

            viewModel.onSelectLocalModelAsset(asset)
            viewModel.onSelectLocalModelConfig(config)
            viewModel.onShowModelConfigSheet(false)

            var successCalls = 0
            viewModel.onSaveLocalModelConfig(onSuccess = { successCalls++ })
            advanceUntilIdle()

            assertEquals(listOf(LocalModelId(asset.metadataId)), saveLocalModelPresetCalls)
            assertEquals(1, successCalls)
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
                com.browntowndev.enclave.domain.model.config.ApiModelAsset(
                    credentials =
                        com.browntowndev.enclave.domain.model.config.ApiCredentials(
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
                    com.browntowndev.enclave.application.usecase.settings.ApiProviderDraftSaveResult(
                        persistedAsset = persistedAsset,
                        createdPreset = null,
                    ),
                )

            viewModel.onStartCreateApiModelAsset()
            viewModel.onApiModelAssetFieldChange(draft)
            viewModel.onApiKeyChange("")

            viewModel.onSaveApiCredentials(onSuccess = { _, _ -> })
            advanceUntilIdle()

            assertEquals(1, saveApiProviderDraftCalls.size)
            assertEquals(ApiCredentialsId(draft.credentialsId), saveApiProviderDraftCalls.single().id)
            assertEquals("", saveApiProviderDraftCalls.single().apiKey)
            assertEquals(
                "OpenAI",
                viewModel.uiState.value.apiProviderEditor.assetDraft
                    ?.displayName,
            )
        }

    @Test
    fun `onConfirmDeletionWithReassignment calls use case`() =
        runTest {
            val target =
                ModelDeletionTarget.LocalModelAsset(
                    com.browntowndev.enclave.domain.model.config
                        .LocalModelId("model-1"),
                )
            val prepared =
                PreparedModelDeletion.Ready(
                    target = target,
                    modelTypesNeedingReassignment = listOf(ModelType.MAIN),
                    reassignmentCandidates = emptyList(),
                )
            prepareModelDeletionUseCase.result = prepared

            // Trigger deletion prep
            viewModel.onDeleteLocalModelAsset(target.id)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.deletion.pendingTarget != null)

            // Confirm deletion
            val replacementConfigId =
                com.browntowndev.enclave.domain.model.config
                    .LocalModelConfigurationId("2")
            viewModel.onConfirmDeletionWithReassignment(replacementLocalConfigId = replacementConfigId, replacementApiConfigId = null)
            advanceUntilIdle()

            assertEquals(
                listOf(
                    FakeExecuteModelDeletionWithReassignmentUseCase.Args(
                        target = target,
                        modelTypesNeedingReassignment = listOf(ModelType.MAIN),
                        replacementLocalConfigId = replacementConfigId,
                        replacementApiConfigId = null,
                        replacementMediaProviderId = null,
                    ),
                ),
                executeDeletionCalls,
            )
            // The deletion flow is complete: no pending target remains.
            assertEquals(null, viewModel.uiState.value.deletion.pendingTarget)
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

            viewModel.onSelectApiModelAsset(asset)
            viewModel.onSelectApiModelConfig(preset)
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
            viewModel.onStartCreateMediaProviderAsset()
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
    fun `onSelectApiModelAsset updates state and resets discovery if scope changes`() =
        runTest {
            val asset1 = MockSettingsData.apiModels[0] // OpenAI
            val asset2 = MockSettingsData.apiModels[1] // Anthropic

            viewModel.onSelectApiModelAsset(asset1)
            advanceUntilIdle()
            assertEquals(
                asset1.credentialsId,
                viewModel.uiState.value.apiProvidersSheet.selectedAsset
                    ?.credentialsId,
            )

            viewModel.onSelectApiModelAsset(asset2)
            advanceUntilIdle()
            assertEquals(
                asset2.credentialsId,
                viewModel.uiState.value.apiProvidersSheet.selectedAsset
                    ?.credentialsId,
            )
            assertEquals(0, viewModel.uiState.value.apiProviderEditor.discovery.models.size)
        }

    @Test
    fun `onApiModelAssetFieldChange resets discovery when provider changes`() =
        runTest {
            val asset = MockSettingsData.apiModels.first()
            viewModel.onSelectApiModelAsset(asset)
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
    fun `onSelectModelType resolves and selects correct asset`() =
        runTest {
            val asset =
                com.browntowndev.enclave.domain.model.config.ApiModelAsset(
                    credentials =
                        com.browntowndev.enclave.domain.model.config.ApiCredentials(
                            id = ApiCredentialsId("api-1"),
                            displayName = "OpenAI",
                            provider = ApiProvider.OPENAI,
                            credentialAlias = "alias-1",
                        ),
                    configurations =
                        listOf(
                            com.browntowndev.enclave.domain.model.config.ApiModelConfiguration(
                                apiCredentialsId = ApiCredentialsId("api-1"),
                                modelId = "gpt-4o",
                                displayName = "Default",
                            ),
                        ),
                )
            val selection =
                ResolvedAssignedModelSelection(
                    apiAsset = asset,
                    apiConfig = null,
                )
            resolveAssignedModelSelectionUseCase.result = selection

            viewModel.onSelectModelType(ModelType.MAIN)
            advanceUntilIdle()

            assertEquals(
                asset.credentials.id.value,
                viewModel.uiState.value.apiProvidersSheet.selectedAsset
                    ?.credentialsId,
            )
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

            viewModel.onSelectMediaProviderAsset(mediaAsset)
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
    fun `onShowByokSheet toggles api providers sheet visibility`() =
        runTest {
            assertFalse(viewModel.uiState.value.home.isApiProvidersSheetOpen)

            viewModel.onShowByokSheet(show = true)

            assertTrue(viewModel.uiState.value.home.isApiProvidersSheetOpen)
            assertTrue(viewModel.uiState.value.apiProvidersSheet.isVisible)
        }

    @Test
    @DisplayName("SET-007 Gen2 hides Juggernaut from assignment and shows disabled reason")
    fun set007_disabledJuggernautHiddenFromAssignment() =
        runTest {
            val juggernautSha = ModelPackTestFixtures.JUGGERNAUT_DIFFUSION_SHA
            val juggernautAsset =
                LocalModelAsset(
                    metadata =
                        LocalModelMetadata(
                            id = LocalModelId("juggernaut-model"),
                            displayName = ModelPackTestFixtures.JUGGERNAUT_PACK_DISPLAY,
                            huggingFaceModelName = "xororz/sdxl-qnn",
                            remoteFileName = ModelPackTestFixtures.JUGGERNAUT_DIFFUSION_FILE,
                            localFileName = ModelPackTestFixtures.JUGGERNAUT_DIFFUSION_FILE,
                            sha256 = juggernautSha,
                            sizeInBytes = 3_747_687_306L,
                            modelFileFormat = ModelFileFormat.BIN,
                            source = DownloadSource.HUGGING_FACE,
                        ),
                    configurations =
                        listOf(
                            LocalModelConfiguration(
                                id =
                                    com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId(
                                        ModelPackTestFixtures.JUGGERNAUT_CONFIG_ID,
                                    ),
                                localModelId = LocalModelId("juggernaut-model"),
                                displayName = ModelPackTestFixtures.JUGGERNAUT_PACK_DISPLAY,
                                maxTokens = 0,
                                contextWindow = 0,
                                temperature = 0.0,
                                topP = 1.0,
                                topK = 1,
                                repetitionPenalty = 1.0,
                                systemPrompt = "",
                                defaultAssignments = listOf(ModelType.IMAGE_EDIT),
                            ),
                        ),
                )
            val juggernautPack =
                ModelPack(
                    packId = ModelPackTestFixtures.JUGGERNAUT_PACK_ID,
                    displayName = ModelPackTestFixtures.JUGGERNAUT_PACK_DISPLAY,
                    slot = ModelType.IMAGE_EDIT,
                    members = listOf(ModelPackMember(ModelPackRole.DIFFUSION, juggernautAsset)),
                )
            val packRow =
                ModelPackSettingsRow(
                    pack = juggernautPack,
                    completeness =
                        ModelPackCompleteness(
                            packId = ModelPackTestFixtures.JUGGERNAUT_PACK_ID,
                            installedCount = 0,
                            totalCount = 2,
                            isComplete = false,
                            members = emptyList(),
                        ),
                    isDiffusionSoftDeleted = false,
                    areUtilityRegistryEntriesAbsent = true,
                    showDownloadAction = false,
                    disabledReason = "Requires Snapdragon 8 Gen 3+ with QNN.",
                    isEligible = false,
                )

            getModelPacksForSettingsUseCase.result = listOf(packRow)
            localModelAssetsStateFlow.value = listOf(juggernautAsset)

            viewModel.onShowModelConfigSheet(show = true)
            advanceUntilIdle()

            val assignmentOptions =
                selectableLocalAssetsForSlot(
                    modelType = ModelTypeUi.IMAGE_EDIT,
                    assets = viewModel.uiState.value.localModelsSheet.models,
                    modelPacks = viewModel.uiState.value.localModelsSheet.modelPacks,
                )
            assertTrue(
                assignmentOptions.none { asset ->
                    asset.configurations.any { it.id == ModelPackTestFixtures.JUGGERNAUT_CONFIG_ID }
                },
            )
            assertEquals(
                "Requires Snapdragon 8 Gen 3+ with QNN.",
                viewModel.uiState.value.localModelsSheet.modelPacks
                    .single()
                    .disabledReason,
            )
        }

    @Test
    @DisplayName("SET-002 Gen2 hides SDXL from assignment and shows disabled reason")
    fun set002_disabledSdxlHiddenFromAssignment() =
        runTest {
            val sdxlSha = ModelPackTestFixtures.SDXL_DIFFUSION_SHA
            val sdxlAsset =
                LocalModelAsset(
                    metadata =
                        LocalModelMetadata(
                            id = LocalModelId("sdxl-model"),
                            displayName = "Stable Diffusion XL",
                            huggingFaceModelName = "xororz/sdxl-qnn",
                            remoteFileName = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                            localFileName = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                            sha256 = sdxlSha,
                            sizeInBytes = 3_504_486_107L,
                            modelFileFormat = ModelFileFormat.BIN,
                            source = DownloadSource.HUGGING_FACE,
                        ),
                    configurations =
                        listOf(
                            LocalModelConfiguration(
                                id =
                                    com.browntowndev.enclave.domain.model.config
                                        .LocalModelConfigurationId("sdxl-local-config"),
                                localModelId = LocalModelId("sdxl-model"),
                                displayName = "Stable Diffusion XL",
                                maxTokens = 0,
                                contextWindow = 0,
                                temperature = 0.0,
                                topP = 1.0,
                                topK = 1,
                                repetitionPenalty = 1.0,
                                systemPrompt = "",
                                defaultAssignments = listOf(ModelType.IMAGE_GENERATION),
                            ),
                        ),
                )
            val sdxlPack =
                ModelPack(
                    packId = "sdxl-t2i",
                    displayName = "Stable Diffusion XL",
                    slot = ModelType.IMAGE_GENERATION,
                    members = listOf(ModelPackMember(ModelPackRole.DIFFUSION, sdxlAsset)),
                )
            val packRow =
                ModelPackSettingsRow(
                    pack = sdxlPack,
                    completeness =
                        ModelPackCompleteness(
                            packId = "sdxl-t2i",
                            installedCount = 0,
                            totalCount = 1,
                            isComplete = false,
                            members = emptyList(),
                        ),
                    isDiffusionSoftDeleted = false,
                    areUtilityRegistryEntriesAbsent = true,
                    showDownloadAction = false,
                    disabledReason = "Requires Snapdragon 8 Gen 3+ with QNN.",
                    isEligible = false,
                )

            getModelPacksForSettingsUseCase.result = listOf(packRow)
            localModelAssetsStateFlow.value = listOf(sdxlAsset)

            viewModel.onShowModelConfigSheet(show = true)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            val assignmentOptions =
                selectableLocalAssetsForSlot(
                    modelType = ModelTypeUi.IMAGE_GENERATION,
                    assets = state.localModelsSheet.models,
                    modelPacks = state.localModelsSheet.modelPacks,
                )
            assertTrue(
                assignmentOptions.none { asset ->
                    asset.configurations.any { it.id == "sdxl-local-config" }
                },
            )
            // The pack row must still surface with the exact Gen2 disabled reason and be ineligible.
            val mappedPack = state.localModelsSheet.modelPacks.firstOrNull { it.packId == "sdxl-t2i" }
            assertNotNull(mappedPack)
            assertEquals("Requires Snapdragon 8 Gen 3+ with QNN.", mappedPack!!.disabledReason)
            assertFalse(mappedPack.isEligible)
        }

    @Test
    @DisplayName("ENC-858 Settings shows declined pack with Download action and updates reactively on decision change")
    fun enc858_declinedPackListedInSettingsAndUpdatesReactively() =
        runTest {
            val sdxlPack = ModelPackTestFixtures.sdxlPack()
            val declinedRow =
                ModelPackSettingsRow(
                    pack = sdxlPack,
                    completeness =
                        ModelPackCompleteness(
                            packId = ModelPackTestFixtures.SDXL_PACK_ID,
                            installedCount = 0,
                            totalCount = 2,
                            isComplete = false,
                            members = emptyList(),
                        ),
                    isDiffusionSoftDeleted = false,
                    areUtilityRegistryEntriesAbsent = true,
                    showDownloadAction = true,
                    isEligible = true,
                    status = OptionalPackStatus.DECLINED,
                )
            advanceUntilIdle()
            getModelPacksForSettingsUseCase.result = listOf(declinedRow)
            optionalPackDecisionPort.setDecision(ModelPackTestFixtures.SDXL_PACK_ID, OptionalPackDecision.DECLINED)

            viewModel.onShowModelConfigSheet(show = true)
            advanceUntilIdle()

            val initialPack =
                viewModel.uiState.value.localModelsSheet.modelPacks
                    .single()
            assertEquals(OptionalPackStatusUi.DECLINED, initialPack.status)
            assertEquals("Declined", initialPack.statusLabel)
            assertTrue(initialPack.showDownloadAction)

            getModelPacksForSettingsUseCase.result =
                listOf(
                    declinedRow.copy(
                        completeness =
                            declinedRow.completeness.copy(
                                installedCount = 2,
                                isComplete = true,
                            ),
                        areUtilityRegistryEntriesAbsent = false,
                        showDownloadAction = false,
                        status = OptionalPackStatus.DOWNLOADED,
                    ),
                )
            optionalPackDecisionPort.setDecision(ModelPackTestFixtures.SDXL_PACK_ID, OptionalPackDecision.CHOSEN)
            advanceUntilIdle()

            val updatedPack =
                viewModel.uiState.value.localModelsSheet.modelPacks
                    .single()
            assertEquals(OptionalPackStatusUi.DOWNLOADED, updatedPack.status)
            assertEquals("Downloaded", updatedPack.statusLabel)
            assertFalse(updatedPack.showDownloadAction)
        }

    @Test
    @DisplayName("ENC-858 Settings refreshes model packs reactively when failed download SHAs change")
    fun enc858_failedDownloadShasFlowRefreshesPacksReactively() =
        runTest {
            val sdxlPack = ModelPackTestFixtures.sdxlPack()
            val row =
                ModelPackSettingsRow(
                    pack = sdxlPack,
                    completeness =
                        ModelPackCompleteness(
                            packId = ModelPackTestFixtures.SDXL_PACK_ID,
                            installedCount = 0,
                            totalCount = 2,
                            isComplete = false,
                            members = emptyList(),
                        ),
                    isDiffusionSoftDeleted = false,
                    areUtilityRegistryEntriesAbsent = true,
                    showDownloadAction = true,
                    isEligible = true,
                    status = OptionalPackStatus.CHOSEN,
                )
            getModelPacksForSettingsUseCase.result = listOf(row)
            viewModel.onShowModelConfigSheet(show = true)
            advanceUntilIdle()

            assertEquals(emptySet<String>(), getModelPacksForSettingsUseCase.lastFailedDownloadShas)

            getModelPacksForSettingsUseCase.result = listOf(row.copy(status = OptionalPackStatus.FAILED))
            modelDownloadOrchestrator.downloadStateFlow.value =
                DownloadState(
                    status = DownloadStatus.DOWNLOADING,
                    currentDownloads =
                        listOf(
                            FileProgress(
                                filename = ModelPackTestFixtures.SDXL_DIFFUSION_FILE,
                                sha256 = ModelPackTestFixtures.SDXL_DIFFUSION_SHA.uppercase(),
                                bytesDownloaded = 0L,
                                totalBytes = 100L,
                                status = FileStatus.FAILED,
                            ),
                        ),
                )
            advanceUntilIdle()

            assertEquals(
                setOf(ModelPackTestFixtures.SDXL_DIFFUSION_SHA.lowercase()),
                getModelPacksForSettingsUseCase.lastFailedDownloadShas,
            )
            val updatedPack =
                viewModel.uiState.value.localModelsSheet.modelPacks
                    .single()
            assertEquals(OptionalPackStatusUi.FAILED, updatedPack.status)
            assertEquals("Download failed", updatedPack.statusLabel)
        }

    @Test
    fun `search save handlers read latest persisted key presence when uiState is unsubscribed`() =
        runTest {
            getAuthStateUseCase.authState.value =
                AuthState.Authenticated(UserProfile("uid", null, null, null))
            val unsubscribedViewModel = createUnsubscribedViewModel()
            settingsFlow.value =
                SettingsData(
                    tavilyKeyPresent = true,
                    xApiKeyPresent = true,
                )

            unsubscribedViewModel.onSearchEnabledChange(true)
            unsubscribedViewModel.onXSearchEnabledChange(true)

            var searchSaved = false
            var xSearchSaved = false
            unsubscribedViewModel.onSaveSearchSkillSettings(onSuccess = { searchSaved = true })
            unsubscribedViewModel.onSaveXSearchSettings(onSuccess = { xSearchSaved = true })
            advanceUntilIdle()

            assertTrue(searchSaved)
            assertTrue(xSearchSaved)
            assertEquals(listOf(true), updateSearchEnabledUseCase.calls)
            assertEquals(listOf(true), updateXSearchEnabledUseCase.calls)
        }

    @Test
    fun `onSelectReusableApiCredential resolves latest asset flow when uiState is unsubscribed`() =
        runTest {
            val unsubscribedViewModel = createUnsubscribedViewModel()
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

            unsubscribedViewModel.onStartCreateApiModelAsset()
            unsubscribedViewModel.onApiProviderAssetDraftChange(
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

            subscribeSettingsUiState(unsubscribedViewModel)
            runCurrent()

            val editor = unsubscribedViewModel.uiState.value.apiProviderEditor
            assertEquals("anthropic-fresh", editor.selectedReusableCredential?.credentialAlias)
            assertEquals("Fresh Anthropic", editor.selectedReusableCredential?.displayName)
        }
}

internal fun testUsageSpendSummaryUseCase(): ObserveUsageSpendSummaryUseCase = FakeObserveUsageSpendSummaryUseCase()

internal fun testUsageSpendDelegate(
    fake: FakeGetProvidedMonthlyUsageUseCase = FakeGetProvidedMonthlyUsageUseCase(),
): SettingsUsageSpendDelegate = SettingsUsageSpendDelegate(fake)
