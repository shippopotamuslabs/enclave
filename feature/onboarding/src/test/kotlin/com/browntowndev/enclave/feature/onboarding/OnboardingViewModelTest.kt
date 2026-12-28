package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.onboarding.CompleteOnboardingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ConfirmAgeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SetAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
import com.browntowndev.enclave.application.usecase.auth.RecordAccountPresenceChoiceUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.config.ProvidedRosterSnapshot
import java.io.IOException

import app.cash.turbine.test
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCaseImpl
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCaseImpl
import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.application.usecase.media.LocalStableDiffusionTargetResolver
import com.browntowndev.enclave.application.usecase.media.SelectLocalImageGenerationBackendUseCase
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeFetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.core.testing.FakeGpuCapability
import com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeModelPackVerifierPort
import com.browntowndev.enclave.core.testing.FakeQnnModelDirectoryPort
import com.browntowndev.enclave.core.testing.FakeUtilityModelFile
import com.browntowndev.enclave.core.testing.FakeFetchApiProviderModelsUseCase
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiReasoningEffortUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaTaskUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SeedEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SetModelEnabledUseCase
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.application.usecase.settings.TestApiProviderConnectionUseCase
import com.browntowndev.enclave.domain.model.inference.DeepSeekEndpoint
import com.browntowndev.enclave.domain.model.inference.ZaiEndpoint
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.FakeResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.testing.FakeTtsProviderPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.onboarding.OnboardingFlowMode
import com.browntowndev.enclave.application.usecase.onboarding.BulkAssignApiProviderUseCase
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SkipOnboardingOptionalSetupUseCase
import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveTtsProviderUseCase
import com.browntowndev.enclave.domain.usecase.usecase.FakeBulkAssignApiProviderUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** Fetch fake that suspends until [gate] completes, so tests can mutate inputs mid-flight. */
private class GatedFetchApiProviderModelsUseCase(
    private val gatedResult: ApiModelCatalogResult,
) : FetchApiProviderModelsUseCase {
    val gate = CompletableDeferred<Unit>()

    override suspend fun invoke(
        provider: ApiProvider,
        currentApiKey: String,
        credentialAlias: String?,
        baseUrl: String?,
    ): ApiModelCatalogResult {
        gate.await()
        return gatedResult
    }
}

/** Decision store whose writes fail, for best-effort optional-setup skip coverage (ENC-860). */
private class FailingOptionalPackDecisionPort : OptionalPackDecisionPort {
    override fun observeDecisions(): Flow<Map<String, OptionalPackDecision>> = flowOf(emptyMap())

    override suspend fun getDecisions(): Map<String, OptionalPackDecision> = emptyMap()

    override suspend fun getDecision(packId: String): OptionalPackDecision = OptionalPackDecision.NOT_CHOSEN

    override suspend fun setDecision(
        packId: String,
        decision: OptionalPackDecision,
    ) {
        throw IllegalStateException("decision store unavailable")
    }

    override suspend fun setDecisions(decisions: Map<String, OptionalPackDecision>) {
        throw IllegalStateException("decision store unavailable")
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherRule::class)
class OnboardingViewModelTest {
    private lateinit var fakeSettingsRepository: FakeSettingsPort
    private lateinit var fakeAuthManager: FakeAuthManager
    private lateinit var fakeEntitlementPort: FakeEntitlementPort
    private lateinit var fakeBulkAssign: FakeBulkAssignApiProviderUseCase

    // ENC-28: fakes from :core:support:testing; the real use cases run over them.
    private lateinit var fakeTtsRepository: FakeTtsProviderPort
    private lateinit var fakeMediaRepository: FakeMediaProviderPort
    private lateinit var fakeFetchModels: FakeFetchApiProviderModelsUseCase
    private lateinit var fakeFetchDetail: FakeFetchApiProviderModelDetailUseCase
    private lateinit var fakeResolveFlowMode: FakeResolveOnboardingFlowModeUseCase
    private lateinit var discoverModels: DiscoverApiModelsUseCase
    private lateinit var saveTts: SaveTtsProviderUseCase
    private lateinit var saveMedia: SaveMediaProviderUseCase
    private lateinit var fakeSetDefaultModel: FakeSetDefaultModelUseCase
    private lateinit var fakeDefaultModelPort: FakeDefaultModelPort
    private lateinit var fakeEnabledModelsPort: FakeEnabledModelsPort
    private lateinit var fakeModelConfigFetcher: FakeModelConfigFetcher
    private lateinit var fakeOptionalPackDecisions: FakeOptionalPackDecisionPort
    private lateinit var skipOnboardingOptionalSetup: SkipOnboardingOptionalSetupUseCase
    private val errorHandler = FakeViewModelErrorHandler()

    private lateinit var viewModel: OnboardingViewModel

    @BeforeEach
    fun setUp() {
        fakeSettingsRepository = FakeSettingsPort()
        fakeAuthManager = FakeAuthManager()
        fakeEntitlementPort = FakeEntitlementPort()
        fakeBulkAssign = FakeBulkAssignApiProviderUseCase()
        fakeTtsRepository = FakeTtsProviderPort()
        fakeMediaRepository = FakeMediaProviderPort()
        // Default: discovery returns an empty catalog.
        fakeFetchModels = FakeFetchApiProviderModelsUseCase()
        fakeFetchDetail = FakeFetchApiProviderModelDetailUseCase()
        fakeResolveFlowMode = FakeResolveOnboardingFlowModeUseCase()
        discoverModels = DiscoverApiModelsUseCase(fakeFetchModels, fakeFetchDetail)
        saveTts = SaveTtsProviderUseCase(fakeTtsRepository)
        saveMedia = SaveMediaProviderUseCase(fakeMediaRepository)
        fakeSetDefaultModel = FakeSetDefaultModelUseCase()
        fakeDefaultModelPort = FakeDefaultModelPort()
        fakeEnabledModelsPort = FakeEnabledModelsPort()
        fakeModelConfigFetcher = FakeModelConfigFetcher()
        fakeOptionalPackDecisions = FakeOptionalPackDecisionPort()
        skipOnboardingOptionalSetup =
            SkipOnboardingOptionalSetupUseCase(fakeModelConfigFetcher, fakeOptionalPackDecisions)

        viewModel =
            OnboardingViewModel(
                completionDeps = OnboardingCompletionDeps(
                confirmAge = ConfirmAgeUseCase(fakeSettingsRepository),
                setAutomaticErrorTracking = SetAutomaticErrorTrackingUseCase(fakeSettingsRepository),
                completeOnboarding = CompleteOnboardingUseCase(fakeSettingsRepository),
                bulkAssignApiProviderUseCase = fakeBulkAssign,
                saveTtsProviderUseCase = saveTts,
                ),
                discoveryDeps = OnboardingDiscoveryDeps(
                discoverApiModelsUseCase = discoverModels,
                saveMediaProviderUseCase = saveMedia,
                setDefaultModelUseCase = fakeSetDefaultModel,
                getDefaultModelsUseCase = GetDefaultModelsUseCaseImpl(fakeDefaultModelPort),
                resolveOnboardingFlowModeUseCase = fakeResolveFlowMode,
                skipOnboardingOptionalSetup = skipOnboardingOptionalSetup,
                observeProvidedRoster =
                        ObserveProvidedRosterUseCase(
                            FakeProvidedCatalogPort(
                                initialRoster =
                                    listOf(
                                        ProvidedRosterModel(
                                            modelId = "google/gemini-3-flash-preview",
                                            displayName = "Google: Gemini 3 Flash Preview",
                                            isMultimodal = true,
                                            contextLength = 0,
                                            promptUsdPerMillion = 0.0,
                                            completionUsdPerMillion = 0.0,
                                            supportsReasoning = false,
                                        ),
                                    ),
                            ),
                        FakeLiveProvidedCatalogPort(
                            initialCatalog =
                                listOf(
                                    ProvidedRosterModel(
                                        modelId = "google/gemini-3-flash-preview",
                                        displayName = "Google: Gemini 3 Flash Preview",
                                        isMultimodal = true,
                                        contextLength = 0,
                                        promptUsdPerMillion = 0.0,
                                        completionUsdPerMillion = 0.0,
                                        supportsReasoning = false,
                                    ),
                                ),
                        ),
                        ),
                        seedEnabledModels = seedEnabledModelsUseCase(),
                        observeEnabledModels = observeEnabledModelsUseCase(),
                        setModelEnabled = setModelEnabledUseCase(),
                ),
                connectionDeps = OnboardingConnectionDeps(
                testApiProviderConnectionUseCase = TestApiProviderConnectionUseCase(fakeFetchModels),
                applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
                fetchApiProviderModelDetailUseCase = fakeFetchDetail,
                ),
                accountDeps = accountDeps(),
                errorHandler = errorHandler,
            )
    }

    private fun seedEnabledModelsUseCase(): SeedEnabledModelsUseCase =
        SeedEnabledModelsUseCase(
            enabledModelsGuard = EnabledModelsGuard(fakeEnabledModelsPort),
            defaultModelPort = fakeDefaultModelPort,
        )

    private fun observeEnabledModelsUseCase(): ObserveEnabledModelsUseCase =
        ObserveEnabledModelsUseCase(fakeEnabledModelsPort)

    private fun setModelEnabledUseCase(): SetModelEnabledUseCase =
        SetModelEnabledUseCase(
            enabledModelsGuard = EnabledModelsGuard(fakeEnabledModelsPort),
            defaultModelPort = fakeDefaultModelPort,
        )

    /**
     * Wraps the real SetDefault gate and lands [replacement] as the
     * live catalog on the first Provided assignment, simulating a
     * live fetch completing between the coordinator pick and the
     * gate's own roster re-read (ENC-1043 R3 race).
     */
    private fun racingSetDefaultUseCase(
        delegate: SetDefaultModelUseCaseImpl,
        live: FakeLiveProvidedCatalogPort,
        replacement: List<ProvidedRosterModel>,
    ): SetDefaultModelUseCase =
        object : SetDefaultModelUseCase {
            private var flipped = false

            override suspend operator fun invoke(
                modelType: ModelType,
                target: DefaultModelTarget,
            ): SetDefaultModelOutcome {
                if (!flipped && target is DefaultModelTarget.Provided) {
                    flipped = true
                    live.updateCatalog(replacement)
                }
                return delegate.invoke(modelType, target)
            }
        }

    /**
     * First Provided assignment clears [rosterPort] and rejects; later
     * calls succeed. Drives the empty-roster-on-retry path (ENC-1043 R4).
     */
    private fun invalidThenClearingSetDefaultUseCase(
        rosterPort: FakeProvidedCatalogPort,
        livePort: FakeLiveProvidedCatalogPort,
    ): SetDefaultModelUseCase =
        object : SetDefaultModelUseCase {
            private var flipped = false

            override suspend operator fun invoke(
                modelType: ModelType,
                target: DefaultModelTarget,
            ): SetDefaultModelOutcome {
                if (!flipped && target is DefaultModelTarget.Provided) {
                    flipped = true
                    livePort.updateCatalog(emptyList())
                    rosterPort.updateSnapshot(
                        ProvidedRosterSnapshot(
                            roster = emptyList(),
                            defaultEnabledModelIds = emptySet(),
                        ),
                    )
                    return SetDefaultModelOutcome.InvalidAssignment("stale pick")
                }
                return SetDefaultModelOutcome.Success
            }
        }

    private fun rosterModel(modelId: String) =
        ProvidedRosterModel(
            modelId = modelId,
            displayName = modelId,
            isMultimodal = true,
            contextLength = 0,
            promptUsdPerMillion = 0.0,
            completionUsdPerMillion = 0.0,
            supportsReasoning = false,
        )

    /** Real SetDefault gate over fakes, so completion tests prove the pick passes it. */
    private fun realSetDefaultUseCase(roster: ObserveProvidedRosterUseCase): SetDefaultModelUseCaseImpl {
        val fetcher =
            fakeModelConfigFetcher.apply {
                persistedCatalogResult = Result.success(ModelPackTestFixtures.parsedCatalog())
            }
        val resolveCatalog = ResolveModelCatalogUseCase(fetcher)
        return SetDefaultModelUseCaseImpl(
            defaultModelRepository = fakeDefaultModelPort,
            apiModelRepository = FakeApiModelPort(),
            localModelRepository = FakeLocalModelPort(),
            verifyModelPackCompleteness =
                VerifyModelPackCompletenessUseCase(
                    modelPackVerifier = FakeModelPackVerifierPort(),
                    resolveModelCatalog = resolveCatalog,
                    capabilityPort = FakeLocalImageGenerationCapability(),
                ),
            resolveModelCatalog = resolveCatalog,
            gpuCapabilityPort = FakeGpuCapability(),
            capabilityPort = FakeLocalImageGenerationCapability(),
            localStableDiffusionTargetResolver =
                LocalStableDiffusionTargetResolver(
                    localModelRepository = FakeLocalModelPort(),
                    utilityModelFilePort = FakeUtilityModelFile(),
                    gpuCapabilityPort = FakeGpuCapability(),
                    capabilityPort = FakeLocalImageGenerationCapability(),
                    selectBackend = SelectLocalImageGenerationBackendUseCase(),
                    qnnModelDirectoryPort = FakeQnnModelDirectoryPort(),
                ),
            optionalPackDecisionPort = FakeOptionalPackDecisionPort(),
            qnnModelDirectoryPort = FakeQnnModelDirectoryPort(),
            enabledModelsGuard = EnabledModelsGuard(fakeEnabledModelsPort),
            observeProvidedRoster = roster,
            byokEnabledModelsGuard =
                com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard(FakeByokEnabledModelsPort()),
            localEnabledModelsGuard =
                com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard(FakeLocalEnabledModelsPort()),
        )
    }

    private fun createViewModelWithRealSetDefault(
        roster: ObserveProvidedRosterUseCase,
        setDefault: SetDefaultModelUseCase = realSetDefaultUseCase(roster),
    ): OnboardingViewModel =
        OnboardingViewModel(
            completionDeps =
                OnboardingCompletionDeps(
                    confirmAge = ConfirmAgeUseCase(fakeSettingsRepository),
                    setAutomaticErrorTracking = SetAutomaticErrorTrackingUseCase(fakeSettingsRepository),
                    completeOnboarding = CompleteOnboardingUseCase(fakeSettingsRepository),
                    bulkAssignApiProviderUseCase = fakeBulkAssign,
                    saveTtsProviderUseCase = saveTts,
                ),
            discoveryDeps =
                OnboardingDiscoveryDeps(
                    discoverApiModelsUseCase = discoverModels,
                    saveMediaProviderUseCase = saveMedia,
                    setDefaultModelUseCase = setDefault,
                    getDefaultModelsUseCase = GetDefaultModelsUseCaseImpl(fakeDefaultModelPort),
                    resolveOnboardingFlowModeUseCase = fakeResolveFlowMode,
                    skipOnboardingOptionalSetup = skipOnboardingOptionalSetup,
                    observeProvidedRoster = roster,
                    seedEnabledModels = seedEnabledModelsUseCase(),
                    observeEnabledModels = observeEnabledModelsUseCase(),
                    setModelEnabled = setModelEnabledUseCase(),
                ),
            connectionDeps =
                OnboardingConnectionDeps(
                    testApiProviderConnectionUseCase = TestApiProviderConnectionUseCase(fakeFetchModels),
                    applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
                    fetchApiProviderModelDetailUseCase = fakeFetchDetail,
                ),
            accountDeps = accountDeps(),
            errorHandler = errorHandler,
        )

    private suspend fun TestScope.driveEntitledToCompletionStep() {
        fakeEntitlementPort.setEntitlementState(EntitlementState.Entitled())
        advanceUntilIdle()
        viewModel.onAgeConfirmedChange(true)
        viewModel.onTosAcceptedChange(true)
        viewModel.onNextStep()
        advanceUntilIdle()
        viewModel.onNextStep()
        advanceUntilIdle()
        viewModel.onRefreshEntitlement()
        assertEquals(OnboardingPlanUi.ENTITLED, viewModel.uiState.value.planState)
        viewModel.onNextStep()
        advanceUntilIdle()
        viewModel.onSkipMedia()
        advanceUntilIdle()
        assertEquals(4, viewModel.uiState.value.currentStep)
    }

    private fun accountDeps(): OnboardingAccountDeps =
        OnboardingAccountDeps(
            loginWithGoogleUseCase =
                LoginWithGoogleUseCase(
                    fakeAuthManager,
                    RecordAccountPresenceChoiceUseCase(fakeSettingsRepository),
                ),
            observeEntitlementStateUseCase = ObserveEntitlementStateUseCase(fakeEntitlementPort),
            retryEntitlementCheckUseCase = com.browntowndev.enclave.application.usecase.security.RetryEntitlementCheckUseCase(fakeEntitlementPort),
            recordAccountPresenceChoiceUseCase = RecordAccountPresenceChoiceUseCase(fakeSettingsRepository),
        )

    private fun createViewModelWithFlowMode(flowMode: OnboardingFlowMode): OnboardingViewModel {
        fakeResolveFlowMode.mode = flowMode
        return OnboardingViewModel(
            completionDeps = OnboardingCompletionDeps(
            confirmAge = ConfirmAgeUseCase(fakeSettingsRepository),
            setAutomaticErrorTracking = SetAutomaticErrorTrackingUseCase(fakeSettingsRepository),
            completeOnboarding = CompleteOnboardingUseCase(fakeSettingsRepository),
            bulkAssignApiProviderUseCase = fakeBulkAssign,
            saveTtsProviderUseCase = saveTts,
            ),
            discoveryDeps = OnboardingDiscoveryDeps(
            discoverApiModelsUseCase = discoverModels,
            saveMediaProviderUseCase = saveMedia,
            setDefaultModelUseCase = fakeSetDefaultModel,
            getDefaultModelsUseCase = GetDefaultModelsUseCaseImpl(fakeDefaultModelPort),
            resolveOnboardingFlowModeUseCase = fakeResolveFlowMode,
            skipOnboardingOptionalSetup = skipOnboardingOptionalSetup,
            observeProvidedRoster =
                ObserveProvidedRosterUseCase(
                    FakeProvidedCatalogPort(
                        initialRoster =
                            listOf(
                                ProvidedRosterModel(
                                    modelId = "google/gemini-3-flash-preview",
                                    displayName = "Google: Gemini 3 Flash Preview",
                                    isMultimodal = true,
                                    contextLength = 0,
                                    promptUsdPerMillion = 0.0,
                                    completionUsdPerMillion = 0.0,
                                    supportsReasoning = false,
                                ),
                            ),
                    ),
                FakeLiveProvidedCatalogPort(
                    initialCatalog =
                        listOf(
                            ProvidedRosterModel(
                                modelId = "google/gemini-3-flash-preview",
                                displayName = "Google: Gemini 3 Flash Preview",
                                isMultimodal = true,
                                contextLength = 0,
                                promptUsdPerMillion = 0.0,
                                completionUsdPerMillion = 0.0,
                                supportsReasoning = false,
                            ),
                        ),
                ),
                ),
                seedEnabledModels = seedEnabledModelsUseCase(),
                observeEnabledModels = observeEnabledModelsUseCase(),
                setModelEnabled = setModelEnabledUseCase(),
            ),
            connectionDeps = OnboardingConnectionDeps(
            testApiProviderConnectionUseCase = TestApiProviderConnectionUseCase(fakeFetchModels),
            applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
                fetchApiProviderModelDetailUseCase = fakeFetchDetail,
            ),
            accountDeps = accountDeps(),
                errorHandler = errorHandler,
        )
    }

    // -------- OB-02 --------

    @Test
    @DisplayName("OB-02 — Step 0 continue disabled when age not confirmed")
    fun `OB-02 step 0 initial state has currentStep 0 and ageConfirmed false`() =
        runTest {
            val state = viewModel.uiState.value

            assertEquals(0, state.currentStep)
            assertFalse(state.ageConfirmed)
        }

    // -------- OB-03 --------

    @Test
    @DisplayName("OB-03 — Step 0 advances to step 1 when age confirmed")
    fun `OB-03 onAgeConfirmedChange true then onNextStep advances to step 1`() =
        runTest {
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(1, state.currentStep)
            assertTrue(state.ageConfirmed)
        }

    // -------- OB-04 --------

    @Test
    @DisplayName("OB-04 — Back on step 0 is no-op")
    fun `OB-04 onPreviousStep on step 0 is no-op`() =
        runTest {
            assertEquals(0, viewModel.uiState.value.currentStep)

            viewModel.onPreviousStep()
            advanceUntilIdle()

            assertEquals(0, viewModel.uiState.value.currentStep)
        }

    // -------- OB-05 --------

    @Test
    @DisplayName("OB-05 — Step 1 API path — model discovery populates model list")
    fun `OB-05 discover models populates discoveredModels list`() =
        runTest {
            val expectedModels =
                listOf(
                    DiscoveredApiModel(id = "openrouter/gpt-4o"),
                    DiscoveredApiModel(id = "openrouter/claude-3-haiku"),
                )
            fakeFetchModels.result = ApiModelCatalogResult(models = expectedModels)

            // Navigate to step 1
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()

            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENROUTER)
            viewModel.onApiKeyChanged("sk-test-key")
            viewModel.onDiscoverModels()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.apiModelDiscovery.isLoading)
            assertEquals(2, state.apiModelDiscovery.models.size)
            assertEquals("openrouter/gpt-4o", state.apiModelDiscovery.models[0].modelId)
            assertNull(state.discoveryError)
        }

    // -------- OB-06 --------

    @Test
    @DisplayName("OB-06 — ENC-588 sign-in step — Skip advances to plan step")
    fun `OB-06 skipping sign-in advances to plan step`() =
        runTest {
            advanceUntilIdle()
            // Navigate to the sign-in step (step 1)
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(1, viewModel.uiState.value.currentStep)

            // Skipping sign-in must work without breaking local-mode users.
            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(2, viewModel.uiState.value.currentStep)
        }

    // -------- OB-07 --------

    @Test
    @DisplayName("OB-07 — Step 1 API path — Continue advances through plan to media step")
    fun `OB-07 onNextStep with API choice key and model advances to media step 3`() =
        runTest {
            // Navigate to step 1
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()

            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENROUTER)
            viewModel.onApiKeyChanged("sk-valid-key")
            viewModel.onApiModelConfigFieldChange(
                viewModel.uiState.value.apiModelPresetDraft.copy(modelId = "openrouter/gpt-4o"),
            )
            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(2, viewModel.uiState.value.currentStep)

            // Plan step continue advances to the optional media step.
            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(3, viewModel.uiState.value.currentStep)
        }

    // -------- OB-08 --------

    @Test
    @DisplayName("OB-08 — Step 1 LOCAL path — Continue skips optional media setup")
    fun `OB-08 selecting LOCAL model choice and calling onNextStep advances to step 3`() =
        runTest {
            // Navigate to step 1
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()

            viewModel.onModelChoiceSelected(ModelChoice.LOCAL)
            viewModel.onNextStep()
            advanceUntilIdle()
            // Plan step continue (no Enclave Cloud plan) advances to media.
            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(3, viewModel.uiState.value.currentStep)
        }

    @Test
    @DisplayName("OB-08b — Back from completion returns to media step")
    fun `OB-08b onPreviousStep from completion returns to media step 3`() =
        runTest {
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onSkipMedia()
            advanceUntilIdle()
            assertEquals(4, viewModel.uiState.value.currentStep)

            viewModel.onPreviousStep()
            advanceUntilIdle()

            assertEquals(3, viewModel.uiState.value.currentStep)
        }

    // -------- OB-09 --------

    @Test
    @DisplayName("OB-09 — Media step — Skip advances to completion without saving")
    fun `OB-09 onSkipMedia advances to completion step 4 and does not call save use cases`() =
        runTest {
            // Navigate to step 2
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENROUTER)
            viewModel.onApiKeyChanged("sk-valid-key")
            viewModel.onApiModelConfigFieldChange(
                viewModel.uiState.value.apiModelPresetDraft.copy(modelId = "openrouter/gpt-4o"),
            )
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(3, viewModel.uiState.value.currentStep)

            viewModel.onSkipMedia()
            advanceUntilIdle()

            assertEquals(4, viewModel.uiState.value.currentStep)
            // Verify no saves were called
            assertTrue(fakeTtsRepository.savedCalls.isEmpty())
            assertTrue(fakeMediaRepository.savedCalls.isEmpty())
        }

    // -------- OB-10 --------

    @Test
    @DisplayName("OB-10 — Step 3 — Complete (API path) persists flags and emits NavigateToChat")
    fun `OB-10 onCompleteOnboarding API path persists flags and emits NavigateToChat`() =
        runTest {
            fakeBulkAssign.resultToReturn = Result.success(ApiCredentialsId("creds-123"))

            // Navigate to step 3 via API path
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENROUTER)
            viewModel.onApiKeyChanged("sk-valid-key")
            viewModel.onApiModelConfigFieldChange(
                viewModel.uiState.value.apiModelPresetDraft.copy(modelId = "openrouter/gpt-4o"),
            )
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onSkipMedia()
            advanceUntilIdle()

            assertEquals(4, viewModel.uiState.value.currentStep)

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertTrue(fakeSettingsRepository.ageConfirmed)
                assertTrue(fakeSettingsRepository.onboardingCompleted)

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())

                val state = viewModel.uiState.value
                assertFalse(state.isSaving)
                assertNull(state.saveError)

                cancelAndIgnoreRemainingEvents()
            }
        }

    // -------- OB-11 --------

    @Test
    @DisplayName("OB-11 — Step 3 — Complete on LOCAL path skips bulk-assign")
    fun `OB-11 onCompleteOnboarding LOCAL path does not call bulkAssign`() =
        runTest {
            // Navigate to step 3 via LOCAL path
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.LOCAL)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(3, viewModel.uiState.value.currentStep)

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(0, fakeBulkAssign.callCount)
                assertTrue(fakeSettingsRepository.onboardingCompleted)

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())

                cancelAndIgnoreRemainingEvents()
            }
        }

    // -------- OB-15 --------

    @Test
    @DisplayName("OB-15 — Save failure sets saveError and does NOT emit NavigateToChat")
    fun `OB-15 onCompleteOnboarding API path with failure sets saveError and emits no event`() =
        runTest {
            fakeBulkAssign.resultToReturn = Result.failure(RuntimeException("Network error"))

            // Navigate to step 3 via API path
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENROUTER)
            viewModel.onApiKeyChanged("sk-valid-key")
            viewModel.onApiModelConfigFieldChange(
                viewModel.uiState.value.apiModelPresetDraft.copy(modelId = "openrouter/gpt-4o"),
            )
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onSkipMedia()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                val state = viewModel.uiState.value
                assertEquals("Failed to save provider", state.saveError)
                assertFalse(state.isSaving)
                assertFalse(fakeSettingsRepository.onboardingCompleted)
                assertEquals(listOf("onboarding.provider.assign"), errorHandler.handledOperationNames)
                assertEquals(listOf(FailureClassification.EXPECTED), errorHandler.handledClassifications)
                assertEquals(listOf("onboarding_provider_assign_failed"), errorHandler.handledMessages)

                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
        }

    // -------- OB-16 --------

    @Test
    @DisplayName("OB-16 — Age-gate checkbox semantics constant equals expected string")
    fun `OB-16 AGE_GATE_CONTENT_DESCRIPTION constant equals expected string`() {
        assertEquals(
            "I confirm I am 18 or older",
            OnboardingViewModel.AGE_GATE_CONTENT_DESCRIPTION,
        )
    }

    // -------- OB-17 --------

    @Test
    @DisplayName("OB-17 — Completing without ageConfirmed=true does NOT set onboardingCompleted")
    fun `OB-17 onCompleteOnboarding without ageConfirmed does not set onboardingCompleted`() =
        runTest {
            // Do NOT call onAgeConfirmedChange(true) — age is never confirmed
            // ageConfirmed stays false throughout; call onCompleteOnboarding() directly
            // (bypassing step validation per spec requirement)

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertFalse(fakeSettingsRepository.onboardingCompleted)
                expectNoEvents()

                val state = viewModel.uiState.value
                assertEquals("Age confirmation is required", state.saveError)

                cancelAndIgnoreRemainingEvents()
            }
        }

    // -------- OB-10b / OB-11b — NavigateToChat carries model choice --------

    @Test
    @DisplayName("OB-10b — API path emits NavigateToChat with ModelChoice.API")
    fun `OB-10b onCompleteOnboarding API path emits NavigateToChat with API model choice`() =
        runTest {
            fakeBulkAssign.resultToReturn = Result.success(ApiCredentialsId("creds-123"))

            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENROUTER)
            viewModel.onApiKeyChanged("sk-valid-key")
            viewModel.onApiModelConfigFieldChange(
                viewModel.uiState.value.apiModelPresetDraft.copy(modelId = "openrouter/gpt-4o"),
            )
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onSkipMedia()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())

                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    @DisplayName("OB-11b — LOCAL path emits NavigateToChat with ModelChoice.LOCAL")
    fun `OB-11b onCompleteOnboarding LOCAL path emits NavigateToChat with LOCAL model choice`() =
        runTest {
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.LOCAL)
            viewModel.onNextStep()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())

                cancelAndIgnoreRemainingEvents()
            }
        }

    // -------- OB-DEFERRED-SAVE --------

    @Test
    @DisplayName("OB-DEFERRED-SAVE — TTS and Media are saved only when onboarding completes")
    fun `TTS and Media drafts are deferred and saved on complete`() =
        runTest {
            fakeBulkAssign.resultToReturn = Result.success(ApiCredentialsId("creds-123"))

            // Navigate to step 2
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENROUTER)
            viewModel.onApiKeyChanged("sk-valid-key")
            viewModel.onApiModelConfigFieldChange(
                viewModel.uiState.value.apiModelPresetDraft.copy(modelId = "openrouter/gpt-4o"),
            )
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()

            // Configure TTS and Media
            val ttsDraft =
                TtsProviderAssetUi(
                    id = "tts-id",
                    displayName = "My TTS",
                    provider = ApiProviderUi.OPENAI,
                    voiceName = "voice",
                    credentialAlias = "openai",
                )
            viewModel.onTtsAssetFieldChange(ttsDraft)
            viewModel.onTtsApiKeyChanged("tts-key")
            viewModel.onTtsProviderConfirmed()

            val mediaDraft =
                MediaProviderAssetUi(
                    id = "media-id",
                    displayName = "My Media",
                    provider = ApiProviderUi.OPENAI,
                    capability = MediaCapabilityUi.IMAGE,
                    modelName = "dall-e-3",
                    credentialAlias = "openai",
                )
            viewModel.mediaCoordinator.onMediaAssetFieldChange(mediaDraft)
            viewModel.mediaCoordinator.onMediaApiKeyChanged("media-key")
            viewModel.mediaCoordinator.onMediaProviderConfirmed()
            advanceUntilIdle()

            // Verify no immediate save
            assertTrue(fakeTtsRepository.savedCalls.isEmpty())
            assertTrue(fakeMediaRepository.savedCalls.isEmpty())

            // Complete onboarding (step 2 -> step 3 -> complete)
            viewModel.onNextStep()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                // Verify deferred saves are performed
                assertEquals(
                    listOf(
                        TtsProviderAsset(
                            id = TtsProviderId("tts-id"),
                            displayName = "My TTS",
                            provider = com.browntowndev.enclave.domain.model.inference.ApiProvider.OPENAI,
                            voiceName = "voice",
                            modelName = null,
                            baseUrl = null,
                            credentialAlias = "openai",
                        ) to "tts-key",
                    ),
                    fakeTtsRepository.savedCalls,
                )
                assertEquals(1, fakeMediaRepository.savedCalls.size)
                val (savedMediaAsset, savedMediaKey) = fakeMediaRepository.savedCalls.single()
                assertEquals(mediaDraft.id, savedMediaAsset.id.value)
                assertEquals("media-key", savedMediaKey)
                assertEquals("dall-e-3", savedMediaAsset.modelName)
                assertEquals("openai", savedMediaAsset.credentialAlias)

                assertTrue(fakeSettingsRepository.onboardingCompleted)
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    // -------- ENC-767 LOCAL + media draft --------

    @Test
    @DisplayName("OB-LOCAL-MEDIA — LOCAL choice with media draft saves media provider and emits NavigateToChat")
    fun `LOCAL with media draft emits NavigateToChat`() =
        runTest {
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.LOCAL)
            viewModel.onNextStep()
            advanceUntilIdle()

            val mediaDraft =
                MediaProviderAssetUi(
                    id = "media-id",
                    displayName = "My Media",
                    provider = ApiProviderUi.OPENAI,
                    capability = MediaCapabilityUi.IMAGE,
                    modelName = "dall-e-3",
                    credentialAlias = "openai",
                )
            viewModel.mediaCoordinator.onMediaAssetFieldChange(mediaDraft)
            viewModel.mediaCoordinator.onMediaApiKeyChanged("media-key")
            viewModel.mediaCoordinator.onMediaProviderConfirmed()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())

                cancelAndIgnoreRemainingEvents()
            }
        }

    // -------- OB-RESTORED --------

    @Test
    @DisplayName("OB-RESTORED-01 — Synced account uses RESTORED flow mode")
    fun `OB-RESTORED-01 init sets RESTORED flow mode when resolver returns RESTORED`() =
        runTest {
            viewModel = createViewModelWithFlowMode(OnboardingFlowMode.RESTORED)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(OnboardingFlowModeUi.RESTORED, state.flowMode)
            assertEquals(ModelChoice.RESTORED, state.selectedModelChoice)
            assertEquals(0, state.currentStep)
        }

    @Test
    @DisplayName("OB-RESTORED-02 — RESTORED flow completes from welcome and skips bulk-assign")
    fun `OB-RESTORED-02 onNextStep from welcome completes and emits RESTORED`() =
        runTest {
            viewModel = createViewModelWithFlowMode(OnboardingFlowMode.RESTORED)
            advanceUntilIdle()

            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)

            viewModel.events.test {
                viewModel.onNextStep()
                advanceUntilIdle()

                assertTrue(fakeSettingsRepository.onboardingCompleted)
                assertTrue(fakeSettingsRepository.ageConfirmed)
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                assertEquals(0, fakeBulkAssign.callCount)
                cancelAndIgnoreRemainingEvents()
            }
        }

    // -------- OB-TOS --------

    @Test
    @DisplayName("OB-TOS-01 — Step 0 continue disabled when TOS not accepted")
    fun `OB-TOS-01 step 0 with age confirmed but TOS not accepted does not advance`() =
        runTest {
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(false)
            viewModel.onNextStep()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(0, state.currentStep)
        }

    @Test
    @DisplayName("OB-TOS-02 — Step 0 continue disabled when age not confirmed but TOS accepted")
    fun `OB-TOS-02 step 0 with age not confirmed but TOS accepted does not advance`() =
        runTest {
            viewModel.onAgeConfirmedChange(false)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(0, state.currentStep)
        }

    @Test
    @DisplayName("OB-TOS-03 — UI state tracks TOS reviewed and accepted changes")
    fun `OB-TOS-03 uiState reflects tosReviewed and tosAccepted updates`() =
        runTest {
            assertFalse(viewModel.uiState.value.tosReviewed)
            assertFalse(viewModel.uiState.value.tosAccepted)

            viewModel.onTosReviewedChange(true)
            assertTrue(viewModel.uiState.value.tosReviewed)

            viewModel.onTosAcceptedChange(true)
            assertTrue(viewModel.uiState.value.tosAccepted)
        }

    @Test
    @DisplayName("OB-TOS-04 — Completing without tosAccepted=true does NOT set onboardingCompleted")
    fun `OB-TOS-04 onCompleteOnboarding without tosAccepted does not set onboardingCompleted`() =
        runTest {
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(false) // TOS not accepted

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertFalse(fakeSettingsRepository.onboardingCompleted)
                expectNoEvents()

                val state = viewModel.uiState.value
                assertEquals("Terms of Service agreement is required", state.saveError)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    @DisplayName("OB-BASEURL-01 — Base URL updates and resets correctly")
    fun `OB-BASEURL-01 base url updates in state and resets on provider selected`() =
        runTest {
            viewModel.onApiModelAssetFieldChange(viewModel.uiState.value.apiModelAssetDraft.copy(baseUrl = "https://custom-api.com"))
            assertEquals("https://custom-api.com", viewModel.uiState.value.apiModelAssetDraft.baseUrl)

            // Shared ProviderSelectionField logic: a custom base URL survives a
            // provider switch; only Zai/DeepSeek force their official defaults.
            viewModel.onProviderSelected(ApiProviderUi.OPENAI)
            assertEquals("https://custom-api.com", viewModel.uiState.value.apiModelAssetDraft.baseUrl)
        }

    @Test
    @DisplayName("OB-BASEURL-02 — Model discovery uses custom base URL if configured")
    fun `OB-BASEURL-02 model discovery passes custom base URL to discovery use case`() =
        runTest {
            // Navigate to step 1
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()

            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENAI)
            viewModel.onApiKeyChanged("sk-test-key")
            viewModel.onApiModelAssetFieldChange(viewModel.uiState.value.apiModelAssetDraft.copy(baseUrl = "https://my-custom-endpoint.com"))
            viewModel.onDiscoverModels()
            advanceUntilIdle()

            assertEquals(1, fakeFetchModels.calls.size)
            assertEquals(ApiProvider.OPENAI, fakeFetchModels.calls.single().provider)
            assertEquals("sk-test-key", fakeFetchModels.calls.single().currentApiKey)
            assertEquals("https://my-custom-endpoint.com", fakeFetchModels.calls.single().baseUrl)
        }

    @Test
    @DisplayName("OB-BASEURL-03 — Onboarding completion passes custom base URL to credentials")
    fun `OB-BASEURL-03 onboarding completion passes custom base URL to credentials`() =
        runTest {
            fakeBulkAssign.resultToReturn = Result.success(ApiCredentialsId("creds-123"))

            // Navigate to step 3 via API path
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENAI)
            viewModel.onApiKeyChanged("sk-valid-key")
            viewModel.onApiModelAssetFieldChange(viewModel.uiState.value.apiModelAssetDraft.copy(baseUrl = "https://my-custom-endpoint.com"))
            viewModel.onApiModelConfigFieldChange(
                viewModel.uiState.value.apiModelPresetDraft.copy(modelId = "gpt-4o"),
            )
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onSkipMedia()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(1, fakeBulkAssign.callCount)
                val credentialsPassed = fakeBulkAssign.lastCredentials
                assertEquals("https://my-custom-endpoint.com", credentialsPassed?.baseUrl)
                cancelAndIgnoreRemainingEvents()
            }
        }

    // -------- ENC-723 shared BYOK draft state --------

    @Test
    fun `discovery search, provider filter and sort update filteredModels`() =
        runTest {
            fakeFetchModels.result =
                ApiModelCatalogResult(
                    models =
                        listOf(
                            DiscoveredApiModel(id = "zeta/z-model", name = "Zeta", created = 30L, promptPrice = 5.0),
                            DiscoveredApiModel(id = "alpha/a-model", name = "Alpha", created = 10L, promptPrice = 1.0),
                            DiscoveredApiModel(id = "alpha/b-model", name = "Beta", created = 20L, promptPrice = 3.0),
                        ),
                )
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENAI)
            viewModel.onApiKeyChanged("sk-test")
            viewModel.onDiscoverModels()
            advanceUntilIdle()

            // Default A_TO_Z by display name.
            assertEquals(
                listOf("alpha/a-model", "alpha/b-model", "zeta/z-model"),
                viewModel.uiState.value.apiModelDiscovery.filteredModels.map { it.modelId },
            )

            viewModel.onUpdateModelSearchQuery("beta")
            assertEquals(
                listOf("alpha/b-model"),
                viewModel.uiState.value.apiModelDiscovery.filteredModels.map { it.modelId },
            )

            viewModel.onUpdateModelSearchQuery("")
            viewModel.onToggleModelProviderFilter("alpha")
            assertEquals(
                listOf("alpha/a-model", "alpha/b-model"),
                viewModel.uiState.value.apiModelDiscovery.filteredModels.map { it.modelId },
            )

            viewModel.onClearModelProviderFilters()
            viewModel.onUpdateModelSortOption(ModelSortOption.PRICE_LOW_TO_HIGH)
            assertEquals(
                listOf("alpha/a-model", "alpha/b-model", "zeta/z-model"),
                viewModel.uiState.value.apiModelDiscovery.filteredModels.map { it.modelId },
            )

            viewModel.onUpdateModelSortOption(ModelSortOption.NEWEST)
            assertEquals(
                listOf("zeta/z-model", "alpha/b-model", "alpha/a-model"),
                viewModel.uiState.value.apiModelDiscovery.filteredModels.map { it.modelId },
            )
        }

    @Test
    fun `metadata defaults are applied when a discovered model is selected`() =
        runTest {
            fakeFetchModels.result =
                ApiModelCatalogResult(
                    models =
                        listOf(
                            DiscoveredApiModel(
                                id = "gpt-4o",
                                name = "GPT-4o",
                                contextWindowTokens = 32000,
                                maxOutputTokens = 4096,
                                promptPrice = 2.5,
                                completionPrice = 10.0,
                                isMultimodal = true,
                            ),
                        ),
                )
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENAI)
            viewModel.onApiKeyChanged("sk-test")
            viewModel.onDiscoverModels()
            advanceUntilIdle()

            viewModel.onApiModelConfigFieldChange(
                viewModel.uiState.value.apiModelPresetDraft.copy(modelId = "gpt-4o"),
            )

            val preset = viewModel.uiState.value.apiModelPresetDraft
            assertEquals("gpt-4o", preset.modelId)
            assertEquals("32000", preset.contextWindow)
            assertEquals("1024", preset.maxTokens)
            assertTrue(preset.isMultimodal)
            assertEquals("2.50", preset.promptPriceUsdPerMillion)
            assertEquals("10.00", preset.completionPriceUsdPerMillion)
            assertEquals(ApiReasoningEffortUi.LOW, preset.reasoningEffort)
        }

    @Test
    fun `test connection transitions to SUCCESS then back to IDLE on key change`() =
        runTest {
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENAI)
            viewModel.onApiKeyChanged("sk-test")

            viewModel.onTestApiProviderConnection()
            advanceUntilIdle()
            assertEquals(ApiConnectionTestStatus.SUCCESS, viewModel.uiState.value.connectionTestStatus)

            viewModel.onApiKeyChanged("sk-other")
            assertEquals(ApiConnectionTestStatus.IDLE, viewModel.uiState.value.connectionTestStatus)
        }

    @Test
    fun `failed test connection returns to IDLE and blank key never calls the use case`() =
        runTest {
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENAI)

            viewModel.onTestApiProviderConnection()
            advanceUntilIdle()
            assertEquals(ApiConnectionTestStatus.IDLE, viewModel.uiState.value.connectionTestStatus)
            assertEquals(0, fakeFetchModels.calls.size)

            fakeFetchModels.failure = RuntimeException("401")
            viewModel.onApiKeyChanged("sk-bad")
            viewModel.onTestApiProviderConnection()
            advanceUntilIdle()
            assertEquals(ApiConnectionTestStatus.IDLE, viewModel.uiState.value.connectionTestStatus)
            assertEquals(1, fakeFetchModels.calls.size)
        }

    @Test
    fun `provider switch resets drafts and applies Zai and DeepSeek base URL defaults`() =
        runTest {
            fakeFetchModels.result =
                ApiModelCatalogResult(models = listOf(DiscoveredApiModel(id = "gpt-4o")))
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENAI)
            viewModel.onApiKeyChanged("sk-test")
            viewModel.onDiscoverModels()
            advanceUntilIdle()
            viewModel.onApiModelConfigFieldChange(
                viewModel.uiState.value.apiModelPresetDraft.copy(modelId = "gpt-4o"),
            )

            viewModel.onProviderSelected(ApiProviderUi.ZAI)

            val zaiState = viewModel.uiState.value
            assertEquals(ApiProviderUi.ZAI, zaiState.selectedProvider)
            assertEquals("", zaiState.apiKey)
            assertEquals("", zaiState.apiModelPresetDraft.modelId)
            assertTrue(zaiState.apiModelDiscovery.models.isEmpty())
            assertEquals(ZaiEndpoint.PUBLIC.baseUrl, zaiState.apiModelAssetDraft.baseUrl)

            viewModel.onProviderSelected(ApiProviderUi.DEEPSEEK)
            assertEquals(DeepSeekEndpoint.OFFICIAL.baseUrl, viewModel.uiState.value.apiModelAssetDraft.baseUrl)
        }

    @Test
    fun `showOpenRouterProvidersSheet opens with empty endpoints and dismiss closes`() =
        runTest {
            // ENC-1168 (F7): the endpoints leg was deleted; the sheet
            // opens directly on the empty state with no fetch.
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENROUTER)
            viewModel.onApiKeyChanged("sk-test")
            viewModel.onApiModelConfigFieldChange(
                viewModel.uiState.value.apiModelPresetDraft.copy(modelId = "openrouter/gpt-4o"),
            )

            viewModel.onShowOpenRouterProvidersSheet(true)
            advanceUntilIdle()

            val openState = viewModel.uiState.value
            assertTrue(openState.isOpenRouterProvidersSheetOpen)
            assertTrue(openState.openRouterEndpointsState.endpoints.isEmpty())
            assertFalse(openState.openRouterEndpointsState.isLoading)

            viewModel.onShowOpenRouterProvidersSheet(false)
            assertFalse(viewModel.uiState.value.isOpenRouterProvidersSheetOpen)
        }

    // -------- ENC-725 shared media form state --------

    @Test
    fun `fetchMediaModels filters discovery to the draft capability`() =
        runTest {
            fakeFetchModels.result =
                ApiModelCatalogResult(
                    models =
                        listOf(
                            DiscoveredApiModel(id = "img-model", isImageGenerationCapable = true),
                            DiscoveredApiModel(id = "vid-model", isVideoGenerationCapable = true),
                            DiscoveredApiModel(id = "plain-model"),
                        ),
                )
            viewModel.mediaCoordinator.onMediaApiKeyChanged("sk-test")
            viewModel.mediaCoordinator.onMediaAssetFieldChange(
                MediaProviderAssetUi(
                    provider = ApiProviderUi.OPENAI,
                    capability = MediaCapabilityUi.IMAGE,
                ),
            )
            viewModel.mediaCoordinator.onFetchMediaModels()
            advanceUntilIdle()

            assertEquals(
                listOf("img-model"),
                viewModel.uiState.value.mediaDiscovery.models.map { it.modelId },
            )
            assertFalse(viewModel.uiState.value.mediaDiscovery.isLoading)
        }

    @Test
    fun `fal model change enriches tasks from model detail fetch`() =
        runTest {
            fakeFetchDetail.detail =
                DiscoveredApiModel(
                    id = "fal-ai/flux",
                    tasks = setOf(com.browntowndev.enclave.domain.model.config.MediaTask.TEXT_TO_IMAGE),
                )
            viewModel.mediaCoordinator.onMediaApiKeyChanged("fal-key")
            viewModel.mediaCoordinator.onMediaAssetFieldChange(
                MediaProviderAssetUi(
                    provider = ApiProviderUi.FAL,
                    capability = MediaCapabilityUi.IMAGE,
                ),
            )
            advanceUntilIdle()

            viewModel.mediaCoordinator.onMediaAssetFieldChange(
                viewModel.uiState.value.mediaProviderAssetDraft.copy(modelName = "fal-ai/flux"),
            )
            advanceUntilIdle()

            assertEquals(
                setOf(MediaTaskUi.TEXT_TO_IMAGE),
                viewModel.uiState.value.mediaProviderAssetDraft.tasks,
            )
        }

    @Test
    fun `fetchTtsModels filters discovery to provider TTS candidates`() =
        runTest {
            fakeFetchModels.result =
                ApiModelCatalogResult(
                    models =
                        listOf(
                            DiscoveredApiModel(id = "gemini-3.1-flash-tts-preview"),
                            DiscoveredApiModel(id = "gemini-2.5-flash-tts"),
                            DiscoveredApiModel(id = "gemini-2.5-flash"),
                        ),
                )
            viewModel.onTtsApiKeyChanged("google-key")
            viewModel.onTtsAssetFieldChange(
                TtsProviderAssetUi(provider = ApiProviderUi.GOOGLE),
            )
            viewModel.onFetchTtsModels()
            advanceUntilIdle()

            assertEquals(
                listOf("gemini-3.1-flash-tts-preview", "gemini-2.5-flash-tts"),
                viewModel.uiState.value.ttsDiscovery.models.map { it.modelId },
            )
            assertFalse(viewModel.uiState.value.ttsDiscovery.isLoading)
        }

    @Test
    fun `media provider switch clears stale model and tasks and unconfirms` () =
        runTest {
            viewModel.mediaCoordinator.onMediaApiKeyChanged("media-key")
            viewModel.mediaCoordinator.onMediaAssetFieldChange(
                MediaProviderAssetUi(
                    id = "media-id",
                    displayName = "My Media",
                    provider = ApiProviderUi.OPENAI,
                    capability = MediaCapabilityUi.IMAGE,
                    tasks = setOf(MediaTaskUi.TEXT_TO_IMAGE),
                    modelName = "dall-e-3",
                    credentialAlias = "openai",
                ),
            )
            viewModel.mediaCoordinator.onMediaProviderConfirmed()
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isMediaConfigured)

            viewModel.mediaCoordinator.onMediaAssetFieldChange(
                viewModel.uiState.value.mediaProviderAssetDraft.copy(provider = ApiProviderUi.FAL),
            )
            advanceUntilIdle()

            val draft = viewModel.uiState.value.mediaProviderAssetDraft
            assertEquals(ApiProviderUi.FAL, draft.provider)
            assertEquals("", draft.modelName)
            assertTrue(draft.tasks.isEmpty())
            assertFalse(viewModel.uiState.value.isMediaConfigured)
        }

    @Test
    fun `media useAsDefault assigns defaults per task on completion` () =
        runTest {
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.mediaCoordinator.onMediaAssetFieldChange(
                MediaProviderAssetUi(
                    id = "media-id",
                    displayName = "My Media",
                    provider = ApiProviderUi.OPENAI,
                    capability = MediaCapabilityUi.IMAGE,
                    tasks = setOf(MediaTaskUi.TEXT_TO_IMAGE, MediaTaskUi.EDIT_IMAGE),
                    modelName = "dall-e-3",
                    credentialAlias = "openai",
                    useAsDefault = true,
                ),
            )
            viewModel.mediaCoordinator.onMediaApiKeyChanged("media-key")
            viewModel.mediaCoordinator.onMediaProviderConfirmed()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(1, fakeMediaRepository.savedCalls.size)
                assertEquals(
                    setOf(
                        FakeSetDefaultModelUseCase.Args(
                            ModelType.IMAGE_GENERATION,
                            com.browntowndev.enclave.domain.model.config.DefaultModelTarget.Media(MediaProviderId("media-id")),
                        ),
                        FakeSetDefaultModelUseCase.Args(
                            ModelType.IMAGE_EDIT,
                            com.browntowndev.enclave.domain.model.config.DefaultModelTarget.Media(MediaProviderId("media-id")),
                        ),
                    ),
                    fakeSetDefaultModel.calls.toSet(),
                )
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `media MUSIC capability leaves image slots unassigned and emits NavigateToChat`() =
        runTest {
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.mediaCoordinator.onMediaCapabilitySelected(MediaCapabilityUi.MUSIC)
            viewModel.mediaCoordinator.onMediaAssetFieldChange(
                MediaProviderAssetUi(
                    id = "music-id",
                    displayName = "My Music",
                    provider = ApiProviderUi.OPENAI,
                    capability = MediaCapabilityUi.MUSIC,
                    modelName = "music-model",
                ),
            )
            viewModel.mediaCoordinator.onMediaApiKeyChanged("media-key")
            viewModel.mediaCoordinator.onMediaProviderConfirmed()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertTrue(fakeSetDefaultModel.calls.isEmpty())
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `leaving Zai adopts the new provider default base URL`() =
        runTest {
            viewModel.onProviderSelected(ApiProviderUi.ZAI)
            viewModel.onApiModelAssetFieldChange(viewModel.uiState.value.apiModelAssetDraft.copy(baseUrl = "https://api.z.ai/api/coding/paas/v4"))

            viewModel.onProviderSelected(ApiProviderUi.OPENAI)

            assertEquals(null, viewModel.uiState.value.apiModelAssetDraft.baseUrl)
        }
    @Test
    fun `stale discovery result is discarded after provider switch`() =
        runTest {
            fakeFetchModels.result =
                ApiModelCatalogResult(models = listOf(DiscoveredApiModel(id = "gpt-4o")))
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENAI)
            viewModel.onApiKeyChanged("sk-test")
            viewModel.onDiscoverModels()

            // Switch provider before the in-flight discovery completes.
            viewModel.onProviderSelected(ApiProviderUi.ANTHROPIC)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(ApiProviderUi.ANTHROPIC, state.selectedProvider)
            assertTrue(state.apiModelDiscovery.models.isEmpty())
        }

    @Test
    fun `stale discovery result is discarded after api key change`() =
        runTest {
            val gatedFetch =
                GatedFetchApiProviderModelsUseCase(
                    ApiModelCatalogResult(models = listOf(DiscoveredApiModel(id = "gpt-4o"))),
                )
            val gatedViewModel =
                OnboardingViewModel(
                    completionDeps = OnboardingCompletionDeps(
                    confirmAge = ConfirmAgeUseCase(fakeSettingsRepository),
                    setAutomaticErrorTracking = SetAutomaticErrorTrackingUseCase(fakeSettingsRepository),
                    completeOnboarding = CompleteOnboardingUseCase(fakeSettingsRepository),
                    bulkAssignApiProviderUseCase = fakeBulkAssign,
                    saveTtsProviderUseCase = saveTts,
                    ),
                    discoveryDeps = OnboardingDiscoveryDeps(
                    discoverApiModelsUseCase = DiscoverApiModelsUseCase(gatedFetch, fakeFetchDetail),
                    saveMediaProviderUseCase = saveMedia,
                    setDefaultModelUseCase = fakeSetDefaultModel,
                    getDefaultModelsUseCase = GetDefaultModelsUseCaseImpl(fakeDefaultModelPort),
                    resolveOnboardingFlowModeUseCase = fakeResolveFlowMode,
                    skipOnboardingOptionalSetup = skipOnboardingOptionalSetup,
                    observeProvidedRoster =
                        ObserveProvidedRosterUseCase(
                            FakeProvidedCatalogPort(
                                initialRoster =
                                    listOf(
                                        ProvidedRosterModel(
                                            modelId = "google/gemini-3-flash-preview",
                                            displayName = "Google: Gemini 3 Flash Preview",
                                            isMultimodal = true,
                                            contextLength = 0,
                                            promptUsdPerMillion = 0.0,
                                            completionUsdPerMillion = 0.0,
                                            supportsReasoning = false,
                                        ),
                                    ),
                            ),
                        FakeLiveProvidedCatalogPort(
                            initialCatalog =
                                listOf(
                                    ProvidedRosterModel(
                                        modelId = "google/gemini-3-flash-preview",
                                        displayName = "Google: Gemini 3 Flash Preview",
                                        isMultimodal = true,
                                        contextLength = 0,
                                        promptUsdPerMillion = 0.0,
                                        completionUsdPerMillion = 0.0,
                                        supportsReasoning = false,
                                    ),
                                ),
                        ),
                        ),
                        seedEnabledModels = seedEnabledModelsUseCase(),
                        observeEnabledModels = observeEnabledModelsUseCase(),
                        setModelEnabled = setModelEnabledUseCase(),
                    ),
                    connectionDeps = OnboardingConnectionDeps(
                    testApiProviderConnectionUseCase = TestApiProviderConnectionUseCase(fakeFetchModels),
                    applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
                        fetchApiProviderModelDetailUseCase = fakeFetchDetail,
                    ),
                    accountDeps = accountDeps(),
                errorHandler = errorHandler,
                )
            gatedViewModel.onModelChoiceSelected(ModelChoice.API)
            gatedViewModel.onProviderSelected(ApiProviderUi.OPENAI)
            gatedViewModel.onApiKeyChanged("sk-first")
            gatedViewModel.onDiscoverModels()

            // Change the key while discovery is in flight, then let it complete.
            gatedViewModel.onApiKeyChanged("sk-second")
            gatedFetch.gate.complete(Unit)
            advanceUntilIdle()

            val state = gatedViewModel.uiState.value
            assertTrue(state.apiModelDiscovery.models.isEmpty())
            assertFalse(state.apiModelDiscovery.isLoading)
        }

    @Test
    fun `stale connection test result does not mark success after key change`() =
        runTest {
            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENAI)
            viewModel.onApiKeyChanged("sk-first")
            viewModel.onTestApiProviderConnection()

            viewModel.onApiKeyChanged("sk-second")
            advanceUntilIdle()

            assertEquals(ApiConnectionTestStatus.IDLE, viewModel.uiState.value.connectionTestStatus)
        }

    @Test
    fun `fal TTS completion is rejected and persists nothing after fal TTS deletion`() =
        runTest {
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.LOCAL)
            viewModel.onNextStep()
            advanceUntilIdle()

            viewModel.onTtsAssetFieldChange(
                TtsProviderAssetUi(
                    displayName = "Fal TTS",
                    provider = ApiProviderUi.FAL,
                    voiceName = "Wise_Woman",
                ),
            )
            viewModel.onTtsApiKeyChanged("fal-key")
            viewModel.onTtsProviderConfirmed()

            viewModel.onNextStep()
            advanceUntilIdle()

            // ENC-1168: fal TTS drafts are rejected typed by
            // SaveTtsProviderUseCase; nothing persists.
            assertEquals(0, fakeTtsRepository.savedCalls.size)
        }

    @Test
    fun `tts useAsDefault assigns default TTS provider on completion`() =
        runTest {
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onTtsAssetFieldChange(
                TtsProviderAssetUi(
                    id = "tts-id",
                    displayName = "My TTS",
                    provider = ApiProviderUi.OPENAI,
                    voiceName = "voice",
                    credentialAlias = "openai",
                    useAsDefault = true,
                ),
            )
            viewModel.onTtsApiKeyChanged("tts-key")
            viewModel.onTtsProviderConfirmed()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(1, fakeTtsRepository.savedCalls.size)
                assertEquals(
                    listOf(
                        FakeSetDefaultModelUseCase.Args(
                            ModelType.TTS,
                            com.browntowndev.enclave.domain.model.config.DefaultModelTarget.Tts(TtsProviderId("tts-id")),
                        ),
                    ),
                    fakeSetDefaultModel.calls,
                )
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `tts provider switch clears stale model and base url and unconfirms`() =
        runTest {
            viewModel.onTtsApiKeyChanged("tts-key")
            viewModel.onTtsAssetFieldChange(
                TtsProviderAssetUi(
                    id = "tts-id",
                    displayName = "My TTS",
                    provider = ApiProviderUi.GOOGLE,
                    voiceName = "Puck",
                    modelName = "gemini-2.5-flash-tts",
                    baseUrl = "https://stale.example.com",
                    credentialAlias = "google",
                ),
            )
            viewModel.onTtsProviderConfirmed()
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isTtsConfigured)

            viewModel.onTtsAssetFieldChange(
                viewModel.uiState.value.ttsProviderAssetDraft.copy(provider = ApiProviderUi.FAL),
            )
            advanceUntilIdle()

            val draft = viewModel.uiState.value.ttsProviderAssetDraft
            assertEquals(ApiProviderUi.FAL, draft.provider)
            assertEquals(null, draft.modelName)
            assertEquals(null, draft.baseUrl)
            assertFalse(viewModel.uiState.value.isTtsConfigured)
        }

    @Test
    fun `discovery failure sets deliberate discoveryError and records handler error`() =
        runTest {
            fakeFetchModels.failure = RuntimeException("catalog boom")

            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()

            viewModel.onModelChoiceSelected(ModelChoice.API)
            viewModel.onProviderSelected(ApiProviderUi.OPENROUTER)
            viewModel.onApiKeyChanged("sk-test")
            viewModel.onDiscoverModels()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.apiModelDiscovery.isLoading)
            assertEquals("Model discovery failed", state.discoveryError)
            assertEquals(listOf("onboarding.model.discovery"), errorHandler.handledOperationNames)
            assertEquals(listOf(FailureClassification.EXPECTED), errorHandler.handledClassifications)
            assertEquals(listOf("onboarding_model_discovery_failed"), errorHandler.handledMessages)
            assertEquals(listOf(""), errorHandler.handledUserMessages)
        }

    // -------- OB-24..OB-27 — optional setup deferred to Settings (ENC-860) --------

    @Test
    @DisplayName("OB-24 — SET_UP_LATER advances to optional offers, then completion")
    fun `OB-24 set up later advances to optional offers then completion`() =
        runTest {
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.SET_UP_LATER)

            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(2, viewModel.uiState.value.currentStep)

            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(3, viewModel.uiState.value.currentStep)

            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(4, viewModel.uiState.value.currentStep)
        }

    @Test
    @DisplayName("OB-25 — SET_UP_LATER completion records not-chosen and skips bulk-assign")
    fun `OB-25 set up later completion records not chosen and skips bulk assign`() =
        runTest {
            fakeModelConfigFetcher.persistedCatalogResult = Result.success(optionalCatalog())
            fakeOptionalPackDecisions.setDecision(ModelPackTestFixtures.PACK_ID, OptionalPackDecision.DECLINED)
            fakeOptionalPackDecisions.setDecision(
                "asset:${ModelPackTestFixtures.STANDALONE_OPTIONAL_FILE}",
                OptionalPackDecision.CHOSEN,
            )

            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.SET_UP_LATER)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(0, fakeBulkAssign.callCount)
                assertTrue(fakeSettingsRepository.onboardingCompleted)
                assertEquals(OptionalPackDecision.NOT_CHOSEN, fakeOptionalPackDecisions.getDecision(ModelPackTestFixtures.PACK_ID))
                assertEquals(
                    OptionalPackDecision.NOT_CHOSEN,
                    fakeOptionalPackDecisions.getDecision("asset:${ModelPackTestFixtures.STANDALONE_OPTIONAL_FILE}"),
                )
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    @DisplayName("OB-26 — SET_UP_LATER completion survives a decision-store failure")
    fun `OB-26 set up later completion survives decision store failure`() =
        runTest {
            fakeModelConfigFetcher.persistedCatalogResult = Result.success(optionalCatalog())
            viewModel =
                OnboardingViewModel(
                    completionDeps = OnboardingCompletionDeps(
                    confirmAge = ConfirmAgeUseCase(fakeSettingsRepository),
                    setAutomaticErrorTracking = SetAutomaticErrorTrackingUseCase(fakeSettingsRepository),
                    completeOnboarding = CompleteOnboardingUseCase(fakeSettingsRepository),
                    bulkAssignApiProviderUseCase = fakeBulkAssign,
                    saveTtsProviderUseCase = saveTts,
                    ),
                    discoveryDeps = OnboardingDiscoveryDeps(
                    discoverApiModelsUseCase = discoverModels,
                    saveMediaProviderUseCase = saveMedia,
                    setDefaultModelUseCase = fakeSetDefaultModel,
                    getDefaultModelsUseCase = GetDefaultModelsUseCaseImpl(fakeDefaultModelPort),
                    resolveOnboardingFlowModeUseCase = fakeResolveFlowMode,
                    skipOnboardingOptionalSetup =
                        SkipOnboardingOptionalSetupUseCase(
                            fakeModelConfigFetcher,
                            FailingOptionalPackDecisionPort(),
                        ),
                    observeProvidedRoster =
                        ObserveProvidedRosterUseCase(
                            FakeProvidedCatalogPort(
                                initialRoster =
                                    listOf(
                                        ProvidedRosterModel(
                                            modelId = "google/gemini-3-flash-preview",
                                            displayName = "Google: Gemini 3 Flash Preview",
                                            isMultimodal = true,
                                            contextLength = 0,
                                            promptUsdPerMillion = 0.0,
                                            completionUsdPerMillion = 0.0,
                                            supportsReasoning = false,
                                        ),
                                    ),
                            ),
                        FakeLiveProvidedCatalogPort(
                            initialCatalog =
                                listOf(
                                    ProvidedRosterModel(
                                        modelId = "google/gemini-3-flash-preview",
                                        displayName = "Google: Gemini 3 Flash Preview",
                                        isMultimodal = true,
                                        contextLength = 0,
                                        promptUsdPerMillion = 0.0,
                                        completionUsdPerMillion = 0.0,
                                        supportsReasoning = false,
                                    ),
                                ),
                        ),
                        ),
                        seedEnabledModels = seedEnabledModelsUseCase(),
                        observeEnabledModels = observeEnabledModelsUseCase(),
                        setModelEnabled = setModelEnabledUseCase(),
                ),
                    connectionDeps = OnboardingConnectionDeps(
                    testApiProviderConnectionUseCase = TestApiProviderConnectionUseCase(fakeFetchModels),
                    applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
                        fetchApiProviderModelDetailUseCase = fakeFetchDetail,
                    ),
                    accountDeps = accountDeps(),
                errorHandler = errorHandler,
                )

            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.SET_UP_LATER)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertTrue(fakeSettingsRepository.onboardingCompleted)
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                assertEquals(listOf("onboarding.optionalSetup.skip"), errorHandler.handledOperationNames)
                assertEquals(listOf(FailureClassification.EXPECTED), errorHandler.handledClassifications)
                assertEquals(listOf(""), errorHandler.handledUserMessages)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    @DisplayName("OB-27 — LOCAL completion leaves stored pack decisions untouched")
    fun `OB-27 local completion leaves stored pack decisions untouched`() =
        runTest {
            fakeModelConfigFetcher.persistedCatalogResult = Result.success(optionalCatalog())
            fakeOptionalPackDecisions.setDecision(ModelPackTestFixtures.PACK_ID, OptionalPackDecision.DECLINED)

            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.LOCAL)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OptionalPackDecision.DECLINED, fakeOptionalPackDecisions.getDecision(ModelPackTestFixtures.PACK_ID))
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    @DisplayName("OB-29 - SET_UP_LATER backs out of completion to media then plan")
    fun `OB-29 set up later backs out of completion to media then plan step`() =
        runTest {
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.SET_UP_LATER)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(4, viewModel.uiState.value.currentStep)

            viewModel.onPreviousStep()

            assertEquals(3, viewModel.uiState.value.currentStep)

            viewModel.onPreviousStep()

            assertEquals(2, viewModel.uiState.value.currentStep)
        }

    @Test
    @DisplayName("OB-30 - Back from completion returns to the media step")
    fun `OB-30 back from completion returns to media step`() =
        runTest {
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onModelChoiceSelected(ModelChoice.LOCAL)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onSkipMedia()
            advanceUntilIdle()
            assertEquals(4, viewModel.uiState.value.currentStep)

            viewModel.onPreviousStep()

            assertEquals(3, viewModel.uiState.value.currentStep)
        }


    // -------- ENC-588 — sign-in to plan to chat flow --------

    @Test
    @DisplayName("ENC588-01 — Google sign-in success marks signed in and advances to plan")
    fun `ENC588-01 sign-in success advances to plan step`() =
        runTest {
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(1, viewModel.uiState.value.currentStep)

            viewModel.onSignInWithGoogle()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(OnboardingSignInUi.SIGNED_IN, state.signInState)
            assertNull(state.signInError)
            assertEquals(2, state.currentStep)
            assertEquals(1, fakeAuthManager.signInCallCount)
            assertEquals(
                AccountPresenceChoice.SignedIn,
                fakeSettingsRepository.settingsFlow.first().accountPresenceChoice,
            )
        }

    @Test
    @DisplayName("ENC507-01 — Continue without an account records the choice and lands on completion")
    fun `ENC507-01 continue without account records choice and skips plan and media`() =
        runTest {
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(1, viewModel.uiState.value.currentStep)

            viewModel.onContinueWithoutAccount()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(OnboardingViewModel.COMPLETION_STEP, state.currentStep)
            assertEquals(OnboardingSignInUi.SIGNED_OUT, state.signInState)
            assertNull(state.signInError)
            assertEquals(
                AccountPresenceChoice.NoAccount,
                fakeSettingsRepository.settingsFlow.first().accountPresenceChoice,
            )
        }

    @Test
    @DisplayName("ENC507-02 — Failed no-account recording surfaces an error and stays on the sign-in step")
    fun `ENC507-02 recording failure keeps user on sign-in step with error`() =
        runTest {
            fakeSettingsRepository.shouldThrowOnUpdateAccountPresenceChoice = true
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(1, viewModel.uiState.value.currentStep)

            viewModel.onContinueWithoutAccount()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(1, state.currentStep)
            assertEquals("Could not save your choice. Please try again.", state.signInError)
            assertNull(fakeSettingsRepository.settingsFlow.first().accountPresenceChoice)
        }

    @Test
    @DisplayName("ENC588-02 — Skipped sign-in shows signed-out plan state")
    fun `ENC588-02 skipped sign-in shows signed-out plan`() =
        runTest {
            fakeEntitlementPort.setEntitlementState(EntitlementState.SignedOut)
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onRefreshEntitlement()

            val state = viewModel.uiState.value
            assertEquals(2, state.currentStep)
            assertEquals(OnboardingPlanUi.SIGNED_OUT, state.planState)
            assertEquals(OnboardingSignInUi.SIGNED_OUT, state.signInState)
        }

    @Test
    @DisplayName("ENC588-03 — Entitled completion seeds the Enclave Cloud default")
    fun `ENC588-03 entitled completion seeds provided default on FAST slot`() =
        runTest {
            fakeEntitlementPort.setEntitlementState(EntitlementState.Entitled())
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onRefreshEntitlement()
            assertEquals(OnboardingPlanUi.ENTITLED, viewModel.uiState.value.planState)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onSkipMedia()
            advanceUntilIdle()
            assertEquals(4, viewModel.uiState.value.currentStep)

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                runCurrent()
                fakeDefaultModelPort.seed(
                    DefaultModelAssignment.fromTarget(
                        ModelType.DEFAULT,
                        DefaultModelTarget.Provided("google/gemini-3-flash-preview"),
                    ),
                )
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                assertEquals(
                    listOf(
                        FakeSetDefaultModelUseCase.Args(
                            modelType = ModelType.DEFAULT,
                            target = DefaultModelTarget.Provided("google/gemini-3-flash-preview"),
                        ),
                    ),
                    fakeSetDefaultModel.calls,
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    @DisplayName("ENC-1042 — Entitled completion prefers first default-enabled roster entry")
    fun `ENC-1042 entitled completion seeds first default-enabled entry`() =
        runTest {
            viewModel =
                OnboardingViewModel(
                    completionDeps =
                        OnboardingCompletionDeps(
                            confirmAge = ConfirmAgeUseCase(fakeSettingsRepository),
                            setAutomaticErrorTracking = SetAutomaticErrorTrackingUseCase(fakeSettingsRepository),
                            completeOnboarding = CompleteOnboardingUseCase(fakeSettingsRepository),
                            bulkAssignApiProviderUseCase = fakeBulkAssign,
                            saveTtsProviderUseCase = saveTts,
                        ),
                    discoveryDeps =
                        OnboardingDiscoveryDeps(
                            discoverApiModelsUseCase = discoverModels,
                            saveMediaProviderUseCase = saveMedia,
                            setDefaultModelUseCase = fakeSetDefaultModel,
                            getDefaultModelsUseCase = GetDefaultModelsUseCaseImpl(fakeDefaultModelPort),
                            resolveOnboardingFlowModeUseCase = fakeResolveFlowMode,
                            skipOnboardingOptionalSetup = skipOnboardingOptionalSetup,
                            observeProvidedRoster =
                                ObserveProvidedRosterUseCase(
                                    FakeProvidedCatalogPort(
                                        initialRoster =
                                            listOf(
                                                ProvidedRosterModel(
                                                    modelId = "google/gemini-3-flash-preview",
                                                    displayName = "Google: Gemini 3 Flash Preview",
                                                    isMultimodal = true,
                                                    contextLength = 1048576,
                                                    promptUsdPerMillion = 0.5,
                                                    completionUsdPerMillion = 3.0,
                                                    supportsReasoning = true,
                                                ),
                                                ProvidedRosterModel(
                                                    modelId = "openai/gpt-5",
                                                    displayName = "OpenAI: GPT-5",
                                                    isMultimodal = true,
                                                    contextLength = 400000,
                                                    promptUsdPerMillion = 1.25,
                                                    completionUsdPerMillion = 10.0,
                                                    supportsReasoning = true,
                                                ),
                                            ),
                                        initialDefaultEnabledModelIds = setOf("openai/gpt-5"),
                                    ),
                                FakeLiveProvidedCatalogPort(
                                    initialCatalog =
                                        listOf(
                                            ProvidedRosterModel(
                                                modelId = "google/gemini-3-flash-preview",
                                                displayName = "Google: Gemini 3 Flash Preview",
                                                isMultimodal = true,
                                                contextLength = 1048576,
                                                promptUsdPerMillion = 0.5,
                                                completionUsdPerMillion = 3.0,
                                                supportsReasoning = true,
                                            ),
                                            ProvidedRosterModel(
                                                modelId = "openai/gpt-5",
                                                displayName = "OpenAI: GPT-5",
                                                isMultimodal = true,
                                                contextLength = 400000,
                                                promptUsdPerMillion = 1.25,
                                                completionUsdPerMillion = 10.0,
                                                supportsReasoning = true,
                                            ),
                                        ),
                                ),
                                ),
                                seedEnabledModels = seedEnabledModelsUseCase(),
                                observeEnabledModels = observeEnabledModelsUseCase(),
                                setModelEnabled = setModelEnabledUseCase(),
                        ),
                    connectionDeps =
                        OnboardingConnectionDeps(
                            testApiProviderConnectionUseCase = TestApiProviderConnectionUseCase(fakeFetchModels),
                            applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
                            fetchApiProviderModelDetailUseCase = fakeFetchDetail,
                        ),
                    accountDeps = accountDeps(),
                    errorHandler = errorHandler,
                )
            fakeEntitlementPort.setEntitlementState(EntitlementState.Entitled())
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onRefreshEntitlement()
            assertEquals(OnboardingPlanUi.ENTITLED, viewModel.uiState.value.planState)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onSkipMedia()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                runCurrent()
                fakeDefaultModelPort.seed(
                    DefaultModelAssignment.fromTarget(
                        ModelType.DEFAULT,
                        DefaultModelTarget.Provided("openai/gpt-5"),
                    ),
                )
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                assertEquals(
                    listOf(
                        FakeSetDefaultModelUseCase.Args(
                            modelType = ModelType.DEFAULT,
                            target = DefaultModelTarget.Provided("openai/gpt-5"),
                        ),
                    ),
                    fakeSetDefaultModel.calls,
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    @DisplayName("ENC-1043 R2 — Empty defaults: completion seeds the fallback pick so SetDefault passes")
    fun `ENC-1043 empty defaults completion succeeds with the fallback roster pick`() =
        runTest {
            val roster =
                ObserveProvidedRosterUseCase(
                    FakeProvidedCatalogPort(
                        initialRoster = listOf(rosterModel("acme/first"), rosterModel("acme/second")),
                        initialDefaultEnabledModelIds = emptySet(),
                    ),
                    FakeLiveProvidedCatalogPort(initialCatalog = listOf(rosterModel("acme/first"), rosterModel("acme/second"))),
                )
            viewModel = createViewModelWithRealSetDefault(roster)
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals("acme/first", fakeDefaultModelPort.getDefault(ModelType.DEFAULT)?.providedModelId)
            val enabled = fakeEnabledModelsPort.getState()
            assertTrue(enabled.isSeeded)
            assertEquals(setOf("acme/first"), enabled.enabledModelIds)
        }

    @Test
    @DisplayName("ENC-1043 R2 — Non-empty defaults: completion seeds defaults and assigns the default pick")
    fun `ENC-1043 non-empty defaults completion seeds defaults and assigns picked default`() =
        runTest {
            val roster =
                ObserveProvidedRosterUseCase(
                    FakeProvidedCatalogPort(
                        initialRoster = listOf(rosterModel("acme/first"), rosterModel("acme/second")),
                        initialDefaultEnabledModelIds = setOf("acme/second"),
                    ),
                    FakeLiveProvidedCatalogPort(initialCatalog = listOf(rosterModel("acme/first"), rosterModel("acme/second"))),
                )
            viewModel = createViewModelWithRealSetDefault(roster)
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals("acme/second", fakeDefaultModelPort.getDefault(ModelType.DEFAULT)?.providedModelId)
            val enabled = fakeEnabledModelsPort.getState()
            assertTrue(enabled.isSeeded)
            assertEquals(setOf("acme/second"), enabled.enabledModelIds)
        }

    @Test
    @DisplayName("ENC-1043 R2 — Live-only default-enabled model seeds the DEFAULT default")
    fun `ENC-1043 completion seeds FAST default from a live-only default-enabled model`() =
        runTest {
            val roster =
                ObserveProvidedRosterUseCase(
                    FakeProvidedCatalogPort(
                        initialRoster = listOf(rosterModel("acme/rc-only")),
                        initialDefaultEnabledModelIds = setOf("acme/live-only"),
                    ),
                    FakeLiveProvidedCatalogPort(initialCatalog = listOf(rosterModel("acme/live-only"))),
                )
            viewModel = createViewModelWithRealSetDefault(roster)
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals("acme/live-only", fakeDefaultModelPort.getDefault(ModelType.DEFAULT)?.providedModelId)
            val enabled = fakeEnabledModelsPort.getState()
            assertTrue(enabled.isSeeded)
            assertEquals(setOf("acme/live-only"), enabled.enabledModelIds)
        }

    @Test
    @DisplayName("ENC-1043 R3 — Already-seeded allowlist lacking the would-be pick assigns an allowlisted model")
    fun `ENC-1043 already-seeded completion assigns an allowlisted model`() =
        runTest {
            fakeEnabledModelsPort.seed(
                EnabledModelsState(enabledModelIds = setOf("acme/second"), isSeeded = true),
            )
            val roster =
                ObserveProvidedRosterUseCase(
                    FakeProvidedCatalogPort(
                        initialRoster = listOf(rosterModel("acme/first"), rosterModel("acme/second")),
                        initialDefaultEnabledModelIds = setOf("acme/first"),
                    ),
                    FakeLiveProvidedCatalogPort(initialCatalog = listOf(rosterModel("acme/first"), rosterModel("acme/second"))),
                )
            viewModel = createViewModelWithRealSetDefault(roster)
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals("acme/second", fakeDefaultModelPort.getDefault(ModelType.DEFAULT)?.providedModelId)
            assertEquals(setOf("acme/second"), fakeEnabledModelsPort.getState().enabledModelIds)
        }

    @Test
    @DisplayName("ENC-1043 R3 — Already-seeded pick prefers a default-enabled model in the intersection")
    fun `ENC-1043 already-seeded completion prefers default-enabled intersection entry`() =
        runTest {
            fakeEnabledModelsPort.seed(
                EnabledModelsState(
                    enabledModelIds = setOf("acme/first", "acme/second"),
                    isSeeded = true,
                ),
            )
            val roster =
                ObserveProvidedRosterUseCase(
                    FakeProvidedCatalogPort(
                        initialRoster = listOf(rosterModel("acme/first"), rosterModel("acme/second")),
                        initialDefaultEnabledModelIds = setOf("acme/second"),
                    ),
                    FakeLiveProvidedCatalogPort(initialCatalog = listOf(rosterModel("acme/first"), rosterModel("acme/second"))),
                )
            viewModel = createViewModelWithRealSetDefault(roster)
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals("acme/second", fakeDefaultModelPort.getDefault(ModelType.DEFAULT)?.providedModelId)
        }

    @Test
    @DisplayName("ENC-1043 R3 — Already-seeded with empty intersection enables the fallback pick")
    fun `ENC-1043 already-seeded empty intersection enables fallback pick`() =
        runTest {
            fakeEnabledModelsPort.seed(
                EnabledModelsState(enabledModelIds = setOf("acme/ghost"), isSeeded = true),
            )
            val roster =
                ObserveProvidedRosterUseCase(
                    FakeProvidedCatalogPort(
                        initialRoster = listOf(rosterModel("acme/first"), rosterModel("acme/second")),
                        initialDefaultEnabledModelIds = emptySet(),
                    ),
                    FakeLiveProvidedCatalogPort(initialCatalog = listOf(rosterModel("acme/first"), rosterModel("acme/second"))),
                )
            viewModel = createViewModelWithRealSetDefault(roster)
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals("acme/first", fakeDefaultModelPort.getDefault(ModelType.DEFAULT)?.providedModelId)
            assertEquals(
                setOf("acme/ghost", "acme/first"),
                fakeEnabledModelsPort.getState().enabledModelIds,
            )
        }

    @Test
    @DisplayName("ENC-1043 R3 — RC default absent from the live catalog is not seeded as a ghost id")
    fun `ENC-1043 ghost RC default absent from live catalog is not seeded`() =
        runTest {
            val roster =
                ObserveProvidedRosterUseCase(
                    FakeProvidedCatalogPort(
                        initialRoster = listOf(rosterModel("acme/rc-only")),
                        initialDefaultEnabledModelIds = setOf("acme/rc-only"),
                    ),
                    FakeLiveProvidedCatalogPort(initialCatalog = listOf(rosterModel("acme/live-only"))),
                )
            viewModel = createViewModelWithRealSetDefault(roster)
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals("acme/live-only", fakeDefaultModelPort.getDefault(ModelType.DEFAULT)?.providedModelId)
            val enabled = fakeEnabledModelsPort.getState()
            assertTrue(enabled.isSeeded)
            assertEquals(setOf("acme/live-only"), enabled.enabledModelIds)
        }

    @Test
    @DisplayName("ENC-1043 R3 — Live catalog landing between pick and assign re-picks within completion")
    fun `ENC-1043 catalog landing mid-completion re-picks and succeeds`() =
        runTest {
            val live = FakeLiveProvidedCatalogPort(initialCatalog = listOf(rosterModel("acme/old")))
            val roster =
                ObserveProvidedRosterUseCase(
                    FakeProvidedCatalogPort(
                        initialRoster = listOf(rosterModel("acme/old")),
                        initialDefaultEnabledModelIds = emptySet(),
                    ),
                    live,
                )
            viewModel =
                createViewModelWithRealSetDefault(
                    roster,
                    racingSetDefaultUseCase(
                        delegate = realSetDefaultUseCase(roster),
                        live = live,
                        replacement = listOf(rosterModel("acme/new")),
                    ),
                )
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals("acme/new", fakeDefaultModelPort.getDefault(ModelType.DEFAULT)?.providedModelId)
            assertTrue("acme/new" in fakeEnabledModelsPort.getState().enabledModelIds)
        }

    @Test
    @DisplayName("ENC-1043 R4 — Throwing seed call reports setup failure instead of crashing")
    fun `ENC-1043 throwing seed call reports failure and does not navigate`() =
        runTest {
            driveEntitledToCompletionStep()
            fakeEnabledModelsPort.failure = IOException("datastore io")

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals("Failed to set up Enclave Cloud", viewModel.uiState.value.saveError)
            assertFalse(viewModel.uiState.value.isSaving)
            assertEquals(
                listOf("onboarding.provided.seedDefault"),
                errorHandler.handledOperationNames,
            )
            assertTrue(errorHandler.handledThrowables.single() is IOException)
        }

    @Test
    @DisplayName("ENC-1043 R4 — Empty roster on retry reports the original rejection")
    fun `ENC-1043 empty roster on retry reports original failure`() =
        runTest {
            val rosterPort =
                FakeProvidedCatalogPort(
                    initialRoster = listOf(rosterModel("acme/old")),
                    initialDefaultEnabledModelIds = emptySet(),
                )
            val livePort = FakeLiveProvidedCatalogPort(initialCatalog = listOf(rosterModel("acme/old")))
            val roster = ObserveProvidedRosterUseCase(rosterPort, livePort)
            viewModel =
                createViewModelWithRealSetDefault(
                    roster,
                    invalidThenClearingSetDefaultUseCase(rosterPort, livePort),
                )
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals("Failed to set up Enclave Cloud", viewModel.uiState.value.saveError)
            assertFalse(viewModel.uiState.value.isSaving)
            assertEquals(
                "stale pick",
                errorHandler.handledThrowables.singleOrNull()?.message,
            )
        }

    @Test
    @DisplayName("ENC-1043 R4 — Second InvalidAssignment exhausts re-pick attempts")
    fun `ENC-1043 second invalid assignment exhausts attempts and reports failure`() =
        runTest {
            fakeSetDefaultModel.outcomeQueue +=
                listOf(
                    SetDefaultModelOutcome.InvalidAssignment("first stale"),
                    SetDefaultModelOutcome.InvalidAssignment("second stale"),
                )
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(2, fakeSetDefaultModel.calls.size)
            assertEquals("Failed to set up Enclave Cloud", viewModel.uiState.value.saveError)
            assertFalse(viewModel.uiState.value.isSaving)
            assertEquals("second stale", errorHandler.handledThrowables.lastOrNull()?.message)
        }

    @Test
    @DisplayName("ENC-1043 R4 — Non-Updated enable in seeded allowlist takes the null-pick failure path")
    fun `ENC-1043 non-updated enable reports failure`() =
        runTest {
            fakeEnabledModelsPort.seed(
                EnabledModelsState(enabledModelIds = setOf("acme/ghost"), isSeeded = true),
            )
            val roster =
                ObserveProvidedRosterUseCase(
                    FakeProvidedCatalogPort(
                        initialRoster = listOf(rosterModel(""), rosterModel("acme/second")),
                        initialDefaultEnabledModelIds = setOf("", "acme/second"),
                    ),
                    FakeLiveProvidedCatalogPort(initialCatalog = listOf(rosterModel(""), rosterModel("acme/second"))),
                )
            viewModel = createViewModelWithRealSetDefault(roster)
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals("Failed to set up Enclave Cloud", viewModel.uiState.value.saveError)
            assertFalse(viewModel.uiState.value.isSaving)
            assertNull(fakeDefaultModelPort.getDefault(ModelType.DEFAULT))
            assertEquals(
                "Provided default model could not be enabled",
                errorHandler.handledThrowables.singleOrNull()?.message,
            )
        }

    @Test
    @DisplayName("ENC588-04 — Not-entitled completion does not seed Enclave Cloud")
    fun `ENC588-04 not entitled completion does not seed provided default`() =
        runTest {
            fakeEntitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onRefreshEntitlement()
            assertEquals(OnboardingPlanUi.NOT_ENTITLED, viewModel.uiState.value.planState)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onSkipMedia()
            advanceUntilIdle()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                assertTrue(fakeSetDefaultModel.calls.isEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    @DisplayName("ENC588-05 — Manual plan refresh picks up a new entitlement reading")
    fun `ENC588-05 manual refresh updates plan state`() =
        runTest {
            fakeEntitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onRefreshEntitlement()
            assertEquals(OnboardingPlanUi.NOT_ENTITLED, viewModel.uiState.value.planState)

            fakeEntitlementPort.setEntitlementState(EntitlementState.Entitled())
            advanceUntilIdle()
            viewModel.onRefreshEntitlement()
            viewModel.onRefreshEntitlement()
            advanceUntilIdle()

            assertEquals(OnboardingPlanUi.ENTITLED, viewModel.uiState.value.planState)
        }

    @Test
    @DisplayName("ENC588-06 — RESTORED completion never seeds Enclave Cloud or forces plan")
    fun `ENC588-06 restored completion bypasses plan and seeding`() =
        runTest {
            fakeEntitlementPort.setEntitlementState(EntitlementState.Entitled())
            viewModel = createViewModelWithFlowMode(OnboardingFlowMode.RESTORED)
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)

            viewModel.events.test {
                viewModel.onNextStep()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                assertTrue(fakeSetDefaultModel.calls.isEmpty())
                assertEquals(0, fakeBulkAssign.callCount)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    @DisplayName("ENC588-07 — Sign-in completing off the sign-in step does not force plan step")
    fun `ENC588-07 sign-in success off sign-in step keeps current step`() =
        runTest {
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(1, viewModel.uiState.value.currentStep)

            viewModel.onSignInWithGoogle()
            advanceUntilIdle()
            assertEquals(2, viewModel.uiState.value.currentStep)

            // Back on the terms step, a second sign-in completion must not
            // yank the user forward to the plan step.
            viewModel.onPreviousStep()
            viewModel.onPreviousStep()
            advanceUntilIdle()
            assertEquals(0, viewModel.uiState.value.currentStep)

            viewModel.onSignInWithGoogle()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(OnboardingSignInUi.SIGNED_IN, state.signInState)
            assertEquals(0, state.currentStep)
        }

    @Test
    @DisplayName("ENC588-08 — Plan refresh shows checking until the next entitlement emission")
    fun `ENC588-08 refresh spinner clears on next entitlement emission`() =
        runTest {
            advanceUntilIdle()
            viewModel.onRefreshEntitlement()
            assertTrue(viewModel.uiState.value.isRefreshingPlan)

            fakeEntitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isRefreshingPlan)
            assertEquals(OnboardingPlanUi.NOT_ENTITLED, state.planState)
        }

    @Test
    @DisplayName("ENC588-09 — Entitled completion waits for the seeded Provided default before navigating")
    fun `ENC588-09 completion does not navigate until seeded provided default is visible`() =
        runTest {
            fakeEntitlementPort.setEntitlementState(EntitlementState.Entitled())
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onRefreshEntitlement()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onSkipMedia()
            advanceUntilIdle()
            assertEquals(4, viewModel.uiState.value.currentStep)

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                runCurrent()

                // The seed write has returned, but the defaults flow has not
                // emitted the Provided assignment yet, so no navigation.
                assertEquals(
                    listOf(
                        FakeSetDefaultModelUseCase.Args(
                            modelType = ModelType.DEFAULT,
                            target = DefaultModelTarget.Provided("google/gemini-3-flash-preview"),
                        ),
                    ),
                    fakeSetDefaultModel.calls,
                )
                expectNoEvents()

                fakeDefaultModelPort.seed(
                    DefaultModelAssignment.fromTarget(
                        ModelType.DEFAULT,
                        DefaultModelTarget.Provided("google/gemini-3-flash-preview"),
                    ),
                )
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    @DisplayName("ENC588-10 — First refresh timeout does not clear the second refresh spinner")
    fun `ENC588-10 second refresh spinner survives first refresh timeout`() =
        runTest {
            advanceUntilIdle()
            viewModel.onRefreshEntitlement()
            assertTrue(viewModel.uiState.value.isRefreshingPlan)

            advanceTimeBy(1_000)
            runCurrent()
            fakeEntitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            runCurrent()
            assertFalse(viewModel.uiState.value.isRefreshingPlan)

            viewModel.onRefreshEntitlement()
            assertTrue(viewModel.uiState.value.isRefreshingPlan)

            // The first tap's timeout fires here; the second spinner belongs
            // to the second tap and must stay up until its own timeout.
            advanceTimeBy(2_000)
            runCurrent()
            assertTrue(viewModel.uiState.value.isRefreshingPlan)

            advanceTimeBy(1_000)
            runCurrent()
            assertFalse(viewModel.uiState.value.isRefreshingPlan)
        }

    private fun optionalCatalog(): ParsedModelCatalog =
        ParsedModelCatalog(
            assets = listOf(ModelPackTestFixtures.diffusionAsset(), ModelPackTestFixtures.standaloneOptionalAsset()),
            packs = listOf(ModelPackTestFixtures.sd15Pack()),
        )

}
