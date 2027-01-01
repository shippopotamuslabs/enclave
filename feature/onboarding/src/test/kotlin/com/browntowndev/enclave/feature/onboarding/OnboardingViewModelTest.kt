package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.onboarding.CompleteOnboardingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ConfirmAgeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SetAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
import com.browntowndev.enclave.application.usecase.auth.RecordAccountPresenceChoiceUseCase
import com.browntowndev.enclave.application.port.billing.CheckoutSessionPort
import com.browntowndev.enclave.application.usecase.billing.StartCheckoutSessionUseCase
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
import com.browntowndev.enclave.core.testing.FakeCheckoutSessionPort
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
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaTaskUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SeedEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SetModelEnabledUseCase
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.FakeResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.testing.FakeTtsProviderPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.onboarding.OnboardingFlowMode
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveTtsProviderUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import kotlinx.coroutines.flow.first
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

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherRule::class)
class OnboardingViewModelTest {
    private lateinit var fakeSettingsRepository: FakeSettingsPort
    private lateinit var fakeAuthManager: FakeAuthManager
    private lateinit var fakeEntitlementPort: FakeEntitlementPort
    private lateinit var fakeCheckoutPort: FakeCheckoutSessionPort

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
    private val errorHandler = FakeViewModelErrorHandler()

    private lateinit var viewModel: OnboardingViewModel

    @BeforeEach
    fun setUp() {
        fakeSettingsRepository = FakeSettingsPort()
        fakeAuthManager = FakeAuthManager()
        fakeEntitlementPort = FakeEntitlementPort()
        fakeCheckoutPort = FakeCheckoutSessionPort()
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
        // ENC-1455 (E10): the shared recording fake writes successful
        // assignments into the defaults port, like the real SetDefault
        // gate. Tests needing a pending emission use a fresh fake with
        // the hook left null and seed the port by hand.
        fakeSetDefaultModel.onSuccess = { modelType, target ->
            fakeDefaultModelPort.setDefault(modelType, target)
        }
        fakeEnabledModelsPort = FakeEnabledModelsPort()
        fakeModelConfigFetcher = FakeModelConfigFetcher()
        fakeOptionalPackDecisions = FakeOptionalPackDecisionPort()
        viewModel = createViewModel()
    }

    private fun defaultProvidedRoster(): ObserveProvidedRosterUseCase =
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
        )

    private fun createViewModel(
        setDefaultModelUseCase: SetDefaultModelUseCase = fakeSetDefaultModel,
        observeProvidedRoster: ObserveProvidedRosterUseCase = defaultProvidedRoster(),
        resolveOnboardingFlowModeUseCase: ResolveOnboardingFlowModeUseCase = fakeResolveFlowMode,
        startCheckoutSessionUseCase: StartCheckoutSessionUseCase = StartCheckoutSessionUseCase(fakeCheckoutPort),
        getDefaultModelsUseCase: com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase =
            GetDefaultModelsUseCaseImpl(fakeDefaultModelPort),
    ): OnboardingViewModel =
        OnboardingViewModel(
            completionDeps =
                OnboardingCompletionDeps(
                    confirmAge = ConfirmAgeUseCase(fakeSettingsRepository),
                    setAutomaticErrorTracking = SetAutomaticErrorTrackingUseCase(fakeSettingsRepository),
                    completeOnboarding = CompleteOnboardingUseCase(fakeSettingsRepository),
                    saveTtsProviderUseCase = saveTts,
                ),
            discoveryDeps =
                OnboardingDiscoveryDeps(
                    discoverApiModelsUseCase = discoverModels,
                    saveMediaProviderUseCase = saveMedia,
                    setDefaultModelUseCase = setDefaultModelUseCase,
                    getDefaultModelsUseCase = getDefaultModelsUseCase,
                    resolveOnboardingFlowModeUseCase = resolveOnboardingFlowModeUseCase,
                    observeProvidedRoster = observeProvidedRoster,
                    seedEnabledModels = seedEnabledModelsUseCase(),
                    observeEnabledModels = observeEnabledModelsUseCase(),
                    setModelEnabled = setModelEnabledUseCase(),
                ),
            fetchApiProviderModelDetailUseCase = fakeFetchDetail,
            accountDeps = accountDeps(startCheckoutSessionUseCase),
            errorHandler = errorHandler,
        )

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
        createViewModel(
            setDefaultModelUseCase = setDefault,
            observeProvidedRoster = roster,
        )

    private suspend fun TestScope.completeExpecting(
        flowMode: OnboardingFlowModeUi,
        step: Int,
    ) {
        viewModel.events.test {
            viewModel.onCompleteOnboarding()
            advanceUntilIdle()

            assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        val state = viewModel.uiState.value
        assertEquals(flowMode, state.flowMode)
        assertEquals(step, state.currentStep)
        assertTrue(fakeSettingsRepository.onboardingCompleted)
    }

    private suspend fun TestScope.applyEntitledPlan() {
        fakeEntitlementPort.setEntitlementState(EntitlementState.Entitled())
        advanceUntilIdle()
    }

    /** ENC-1455: a RESTORED user's synced Provided default sits in the defaults flow. */
    private fun seedSyncedProvidedDefault() {
        fakeDefaultModelPort.seed(
            DefaultModelAssignment.fromTarget(
                ModelType.DEFAULT,
                DefaultModelTarget.Provided("google/gemini-3-flash-preview"),
            ),
        )
    }

    private suspend fun TestScope.driveEntitledToPlanStep() {
        applyEntitledPlan()
        viewModel.onAgeConfirmedChange(true)
        viewModel.onTosAcceptedChange(true)
        viewModel.onNextStep()
        advanceUntilIdle()
        viewModel.onNextStep()
        advanceUntilIdle()
    }

    private suspend fun TestScope.driveNotEntitledToPlanStep() {
        fakeEntitlementPort.setEntitlementState(EntitlementState.NotEntitled)
        advanceUntilIdle()
        viewModel.onAgeConfirmedChange(true)
        viewModel.onTosAcceptedChange(true)
        viewModel.onNextStep()
        advanceUntilIdle()
        viewModel.onNextStep()
        advanceUntilIdle()
        assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)
    }

    private suspend fun TestScope.driveEntitledToMediaStep() {
        driveEntitledToPlanStep()
        viewModel.onNextStep()
        advanceUntilIdle()
    }

    private suspend fun TestScope.driveEntitledToCompletionStep() {
        driveEntitledToPlanStep()
        viewModel.onRefreshEntitlement()
        assertEquals(OnboardingPlanUi.ENTITLED, viewModel.uiState.value.planState)
        viewModel.onNextStep()
        advanceUntilIdle()
        viewModel.onNextStep()
        advanceUntilIdle()
        assertEquals(4, viewModel.uiState.value.currentStep)
    }

    private fun accountDeps(
        startCheckoutSessionUseCase: StartCheckoutSessionUseCase = StartCheckoutSessionUseCase(fakeCheckoutPort),
    ): OnboardingAccountDeps =
        OnboardingAccountDeps(
            loginWithGoogleUseCase =
                LoginWithGoogleUseCase(
                    fakeAuthManager,
                    RecordAccountPresenceChoiceUseCase(fakeSettingsRepository),
                ),
            observeEntitlementStateUseCase = ObserveEntitlementStateUseCase(fakeEntitlementPort),
            retryEntitlementCheckUseCase = com.browntowndev.enclave.application.usecase.security.RetryEntitlementCheckUseCase(fakeEntitlementPort),
            startCheckoutSessionUseCase = startCheckoutSessionUseCase,
        )

    private fun createViewModelWithFlowMode(flowMode: OnboardingFlowMode): OnboardingViewModel {
        fakeResolveFlowMode.mode = flowMode
        return createViewModel()
    }

    /**
     * ViewModel over the real flow-mode resolver with synced credentials
     * seeded, so entitlement-driven seating (ENC-1452 C1/C2/C4) runs the
     * production resolution path against [fakeEntitlementPort].
     */
    private fun createViewModelWithRealResolver(entitlement: EntitlementState): OnboardingViewModel {
        fakeEntitlementPort.setEntitlementState(entitlement)
        val apiModelPort =
            FakeApiModelPort().apply {
                seedCredentials(
                    listOf(
                        com.browntowndev.enclave.domain.model.config.ApiCredentials(
                            id = com.browntowndev.enclave.domain.model.config.ApiCredentialsId("cred-1"),
                            displayName = "OpenRouter",
                            provider = ApiProvider.OPENROUTER,
                            credentialAlias = "openrouter",
                        ),
                    ),
                )
            }
        val realResolver =
            com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCaseImpl(
                apiModelRepository = apiModelPort,
                activeModelProvider = com.browntowndev.enclave.core.testing.FakeActiveModelProvider(),
                observeEntitlementStateUseCase = ObserveEntitlementStateUseCase(fakeEntitlementPort),
            )
        return createViewModel(resolveOnboardingFlowModeUseCase = realResolver)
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

    // -------- OB-06 --------

    @Test
    @DisplayName("OB-06 — ENC-1451 sign-in required — signed-out next stays on sign-in step")
    fun `OB-06 signed-out next does not advance from sign-in step`() =
        runTest {
            advanceUntilIdle()
            // Navigate to the sign-in step (step 1)
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(1, viewModel.uiState.value.currentStep)
            assertEquals(OnboardingSignInUi.SIGNED_OUT, viewModel.uiState.value.signInState)

            // Sign-in is required (ENC-1451): repeated next never advances,
            // never records a no-account choice, and never reaches completion.
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(1, state.currentStep)
            assertEquals(OnboardingSignInUi.SIGNED_OUT, state.signInState)
            assertNull(fakeSettingsRepository.settingsFlow.first().accountPresenceChoice)
        }

    // -------- OB-07 --------

    @Test
    @DisplayName("OB-07 — Continue advances through sign-in and plan to media step")
    fun `OB-07 onNextStep advances through plan to media step 3`() =
        runTest {
            driveEntitledToPlanStep()
            assertEquals(2, viewModel.uiState.value.currentStep)

            // Plan step continue advances to the optional media step.
            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(3, viewModel.uiState.value.currentStep)
        }

    @Test
    @DisplayName("OB-08b — Back from completion returns to media step")
    fun `OB-08b onPreviousStep from completion returns to media step 3`() =
        runTest {
            driveEntitledToMediaStep()
            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(4, viewModel.uiState.value.currentStep)

            viewModel.onPreviousStep()
            advanceUntilIdle()

            assertEquals(3, viewModel.uiState.value.currentStep)
        }

    // -------- OB-09 --------

    @Test
    @DisplayName("OB-09 — Media step — Continue advances to completion without saving")
    fun `OB-09 onNextStep from media advances to completion step 4 and does not call save use cases`() =
        runTest {
            driveEntitledToMediaStep()

            assertEquals(3, viewModel.uiState.value.currentStep)

            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(4, viewModel.uiState.value.currentStep)
            // Verify no saves were called
            assertTrue(fakeTtsRepository.savedCalls.isEmpty())
            assertTrue(fakeMediaRepository.savedCalls.isEmpty())
        }

    // -------- OB-10 --------

    @Test
    @DisplayName("OB-10 — Step 3 — Complete persists flags and emits NavigateToChat")
    fun `OB-10 onCompleteOnboarding persists flags and emits NavigateToChat`() =
        runTest {
            driveEntitledToMediaStep()
            viewModel.onNextStep()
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

    // -------- OB-DEFERRED-SAVE --------

    @Test
    @DisplayName("OB-DEFERRED-SAVE — TTS and Media are saved only when onboarding completes")
    fun `TTS and Media drafts are deferred and saved on complete`() =
        runTest {
            driveEntitledToMediaStep()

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
    @DisplayName("OB-LOCAL-MEDIA — Media draft saves media provider and emits NavigateToChat")
    fun `media draft emits NavigateToChat`() =
        runTest {
            driveEntitledToPlanStep()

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
            assertEquals(0, state.currentStep)
        }

    @Test
    @DisplayName("OB-RESTORED-02 — RESTORED flow completes from welcome")
    fun `OB-RESTORED-02 onNextStep from welcome completes`() =
        runTest {
            viewModel = createViewModelWithFlowMode(OnboardingFlowMode.RESTORED)
            advanceUntilIdle()

            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            seedSyncedProvidedDefault()

            viewModel.events.test {
                viewModel.onNextStep()
                advanceUntilIdle()

                assertTrue(fakeSettingsRepository.onboardingCompleted)
                assertTrue(fakeSettingsRepository.ageConfirmed)
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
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
            applyEntitledPlan()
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
                            ModelType.DEFAULT,
                            DefaultModelTarget.Provided("google/gemini-3-flash-preview"),
                        ),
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
            applyEntitledPlan()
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

                // Only the entitled Provided seed assigns a default; the
                // MUSIC capability leaves the image slots unassigned.
                assertEquals(
                    listOf(
                        FakeSetDefaultModelUseCase.Args(
                            ModelType.DEFAULT,
                            DefaultModelTarget.Provided("google/gemini-3-flash-preview"),
                        ),
                    ),
                    fakeSetDefaultModel.calls,
                )
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }


    @Test
    fun `media peek at music then back keeps confirmed image override and saves it`() =
        runTest {
            applyEntitledPlan()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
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
            viewModel.mediaCoordinator.onMediaApiKeyChanged("media-key")
            viewModel.mediaCoordinator.onMediaProviderConfirmed()
            advanceUntilIdle()

            // ENC-1376 D1: opening the music row snapshots first; Back
            // restores, so the peek cannot move or destroy the override.
            viewModel.mediaCoordinator.onMediaCapabilitySelected(MediaCapabilityUi.MUSIC)
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isMediaConfigured)

            viewModel.mediaCoordinator.restoreMediaConfigureSnapshot()
            advanceUntilIdle()

            val restored = viewModel.uiState.value
            assertTrue(restored.isMediaConfigured)
            assertEquals(MediaCapabilityUi.IMAGE, restored.mediaProviderAssetDraft.capability)
            assertEquals("My Media", restored.mediaProviderAssetDraft.displayName)
            assertEquals("dall-e-3", restored.mediaProviderAssetDraft.modelName)
            assertEquals("media-key", restored.mediaApiKey)

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(1, fakeMediaRepository.savedCalls.size)
                val (savedAsset, savedKey) = fakeMediaRepository.savedCalls.single()
                assertEquals(MediaCapability.IMAGE, savedAsset.capability)
                assertEquals("My Media", savedAsset.displayName)
                assertEquals("media-key", savedKey)
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `fal TTS completion is rejected and persists nothing after fal TTS deletion`() =
        runTest {
            driveEntitledToPlanStep()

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
            applyEntitledPlan()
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
                            ModelType.DEFAULT,
                            DefaultModelTarget.Provided("google/gemini-3-flash-preview"),
                        ),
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
    fun `tts reopen edit then back keeps confirmed override and saves original key`() =
        runTest {
            applyEntitledPlan()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onTtsAssetFieldChange(
                TtsProviderAssetUi(
                    id = "tts-id",
                    displayName = "My TTS",
                    provider = ApiProviderUi.OPENAI,
                    voiceName = "voice",
                    credentialAlias = "openai",
                ),
            )
            viewModel.onTtsApiKeyChanged("tts-key")
            viewModel.onTtsProviderConfirmed()
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isTtsConfigured)

            // ENC-1376 D1: reopen snapshots; editing the key unconfirms;
            // Back restores draft, key, and the confirmed flag.
            viewModel.onTtsConfigureOpened()
            viewModel.onTtsApiKeyChanged("edited-key")
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isTtsConfigured)

            viewModel.onTtsConfigureBack()
            advanceUntilIdle()

            val restored = viewModel.uiState.value
            assertTrue(restored.isTtsConfigured)
            assertEquals("tts-key", restored.ttsApiKey)
            assertEquals("My TTS", restored.ttsProviderAssetDraft.displayName)

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(1, fakeTtsRepository.savedCalls.size)
                val (savedAsset, savedKey) = fakeTtsRepository.savedCalls.single()
                assertEquals("My TTS", savedAsset.displayName)
                assertEquals("tts-key", savedKey)
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    // -------- OB-24 — step walk to completion --------

    @Test
    @DisplayName("OB-24 — Advances through plan and media to completion")
    fun `OB-24 advancing steps reaches completion`() =
        runTest {
            driveEntitledToPlanStep()

            assertEquals(2, viewModel.uiState.value.currentStep)

            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(3, viewModel.uiState.value.currentStep)

            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(4, viewModel.uiState.value.currentStep)
        }

    @Test
    @DisplayName("OB-29 - Backs out of completion to media then plan")
    fun `OB-29 backs out of completion to media then plan step`() =
        runTest {
            driveEntitledToMediaStep()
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
            driveEntitledToMediaStep()
            viewModel.onNextStep()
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
    @DisplayName("ENC-1451-02 — Sign-in failure stays on the sign-in step with an error")
    fun `ENC1451-02 sign-in failure keeps user on sign-in step with error`() =
        runTest {
            fakeAuthManager.signInResult = Result.failure(RuntimeException("sign-in unavailable"))
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(1, viewModel.uiState.value.currentStep)

            viewModel.onSignInWithGoogle()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(1, state.currentStep)
            assertEquals(OnboardingSignInUi.SIGNED_OUT, state.signInState)
            assertEquals("sign-in unavailable", state.signInError)
        }

    @Test
    @DisplayName("ENC-1451-03 — Signed-out reading past sign-in routes back to the sign-in step")
    fun `ENC1451-03 signed-out entitlement on plan step routes to sign-in`() =
        runTest {
            driveEntitledToPlanStep()
            assertEquals(2, viewModel.uiState.value.currentStep)
            assertEquals(OnboardingPlanUi.ENTITLED, viewModel.uiState.value.planState)

            fakeEntitlementPort.setEntitlementState(EntitlementState.SignedOut)
            advanceUntilIdle()

            var state = viewModel.uiState.value
            assertEquals(OnboardingViewModel.SIGN_IN_STEP, state.currentStep)
            assertEquals(OnboardingPlanUi.SIGNED_OUT, state.planState)
            assertEquals(OnboardingSignInUi.SIGNED_OUT, state.signInState)

            viewModel.onNextStep()
            advanceUntilIdle()
            state = viewModel.uiState.value
            assertEquals(OnboardingViewModel.SIGN_IN_STEP, state.currentStep)
        }

    @Test
    @DisplayName("ENC588-03 — Entitled completion seeds the Enclave Cloud default")
    fun `ENC588-03 entitled completion seeds provided default on FAST slot`() =
        runTest {
            driveEntitledToPlanStep()
            viewModel.onRefreshEntitlement()
            assertEquals(OnboardingPlanUi.ENTITLED, viewModel.uiState.value.planState)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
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
                createViewModel(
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
                )
            driveEntitledToPlanStep()
            viewModel.onRefreshEntitlement()
            assertEquals(OnboardingPlanUi.ENTITLED, viewModel.uiState.value.planState)
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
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
    @DisplayName("ENC-1451-04 — Not entitled never reaches media or completion")
    fun `ENC1451-04 not entitled plan next stays on plan step`() =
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
            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)

            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)

            viewModel.onNextStep()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(OnboardingViewModel.PLAN_STEP, state.currentStep)
            assertFalse(fakeSettingsRepository.onboardingCompleted)
            assertTrue(fakeSetDefaultModel.calls.isEmpty())
        }

    @Test
    @DisplayName("ENC-1451-05 — Checking plan state never advances to media or completion")
    fun `ENC1451-05 checking plan next stays on plan step`() =
        runTest {
            driveEntitledToPlanStep()
            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)

            fakeEntitlementPort.setEntitlementState(EntitlementState.Checking)
            advanceUntilIdle()
            assertEquals(OnboardingPlanUi.UNKNOWN, viewModel.uiState.value.planState)

            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)
            assertFalse(fakeSettingsRepository.onboardingCompleted)
        }

    @Test
    @DisplayName("ENC-1451-06 — Error plan state never advances to media or completion")
    fun `ENC1451-06 error plan next stays on plan step`() =
        runTest {
            driveEntitledToPlanStep()
            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)

            fakeEntitlementPort.setEntitlementState(EntitlementState.Error)
            advanceUntilIdle()
            assertEquals(OnboardingPlanUi.ERROR, viewModel.uiState.value.planState)

            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)
            assertFalse(fakeSettingsRepository.onboardingCompleted)
        }

    @Test
    @DisplayName("ENC-1451-07 — Entitlement revoked on media step routes back to plan")
    fun `ENC1451-07 not entitled on media routes back to plan step`() =
        runTest {
            driveEntitledToMediaStep()
            assertEquals(OnboardingViewModel.MEDIA_STEP, viewModel.uiState.value.currentStep)

            fakeEntitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            advanceUntilIdle()
            assertEquals(OnboardingPlanUi.NOT_ENTITLED, viewModel.uiState.value.planState)
            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)

            viewModel.onNextStep()
            advanceUntilIdle()

            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)
            assertFalse(fakeSettingsRepository.onboardingCompleted)
        }

    @Test
    @DisplayName("ENC-1451-08 — Entitlement revoked on completion step blocks completion save")
    fun `ENC1451-08 revoked on completion routes to plan and complete does not persist`() =
        runTest {
            driveEntitledToCompletionStep()
            assertEquals(OnboardingViewModel.COMPLETION_STEP, viewModel.uiState.value.currentStep)

            fakeEntitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            advanceUntilIdle()
            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            val state = viewModel.uiState.value
            assertFalse(state.isSaving)
            assertEquals("Enclave Cloud subscription required", state.saveError)
            assertFalse(fakeSettingsRepository.onboardingCompleted)
        }

    @Test
    @DisplayName("ENC-1451-09 — Past step 0 the frozen FULL mode completes without flipping to RESTORED (ENC-1452)")
    fun `ENC1451-09 past step 0 refresh freeze keeps FULL and completion works`() =
        runTest {
            applyEntitledPlan()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(OnboardingViewModel.SIGN_IN_STEP, viewModel.uiState.value.currentStep)
            assertEquals(OnboardingFlowModeUi.FULL, viewModel.uiState.value.flowMode)

            fakeResolveFlowMode.mode = OnboardingFlowMode.RESTORED

            completeExpecting(OnboardingFlowModeUi.FULL, OnboardingViewModel.SIGN_IN_STEP)
        }

    @Test
    @DisplayName("ENC-1452-01 — RESTORED resolution landing on step 0 settles and completes")
    fun `ENC1452-01 restored resolution at step 0 settles to RESTORED and completes`() =
        runTest {
            advanceUntilIdle()
            assertEquals(OnboardingFlowModeUi.FULL, viewModel.uiState.value.flowMode)
            assertEquals(0, viewModel.uiState.value.currentStep)

            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            fakeResolveFlowMode.mode = OnboardingFlowMode.RESTORED
            seedSyncedProvidedDefault()

            completeExpecting(OnboardingFlowModeUi.RESTORED, 0)
        }

    @Test
    @DisplayName("ENC-1452-02 — Mid-wizard flip at the plan step stays frozen in FULL (ENC-1452)")
    fun `ENC1452-02 past step 0 at plan step refresh does not flip or yank the step`() =
        runTest {
            driveEntitledToPlanStep()
            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)
            assertEquals(OnboardingFlowModeUi.FULL, viewModel.uiState.value.flowMode)

            fakeResolveFlowMode.mode = OnboardingFlowMode.RESTORED

            completeExpecting(OnboardingFlowModeUi.FULL, OnboardingViewModel.PLAN_STEP)
        }

    @Test
    @DisplayName("ENC-1452-03 — Welcome step cannot be left before first resolution lands (C1)")
    fun `ENC1452-03 continue at step 0 does not advance while resolution pending`() =
        runTest {
            viewModel = createViewModelWithRealResolver(EntitlementState.Checking)
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)

            // Resolution still suspended on the held Checking verdict:
            // CONTINUE must not leave step 0 under the default FULL mode.
            viewModel.onNextStep()
            assertEquals(0, viewModel.uiState.value.currentStep)
            assertFalse(viewModel.uiState.value.isFlowModeResolved)

            fakeEntitlementPort.setEntitlementState(EntitlementState.Entitled())
            advanceUntilIdle()

            val settled = viewModel.uiState.value
            assertEquals(OnboardingFlowModeUi.RESTORED, settled.flowMode)
            assertEquals(0, settled.currentStep)
            assertTrue(settled.isFlowModeResolved)
            seedSyncedProvidedDefault()

            viewModel.events.test {
                viewModel.onNextStep()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(fakeSettingsRepository.onboardingCompleted)
        }

    @Test
    @DisplayName("ENC-1452-04 — Entitled verdict after placeholder SignedOut seats RESTORED at step 0 (C2)")
    fun `ENC1452-04 placeholder SignedOut FULL then entitled verdict seats RESTORED`() =
        runTest {
            viewModel = createViewModelWithRealResolver(EntitlementState.SignedOut)
            advanceUntilIdle()

            val placeholder = viewModel.uiState.value
            assertEquals(OnboardingFlowModeUi.FULL, placeholder.flowMode)
            assertEquals(0, placeholder.currentStep)
            assertTrue(placeholder.isFlowModeResolved)

            fakeEntitlementPort.setEntitlementState(EntitlementState.Entitled())
            advanceUntilIdle()

            val seated = viewModel.uiState.value
            assertEquals(OnboardingFlowModeUi.RESTORED, seated.flowMode)
            assertEquals(0, seated.currentStep)
        }

    @Test
    @DisplayName("ENC-1452-05 — Duplicate complete during suspended refresh saves once (C4)")
    fun `ENC1452-05 double complete during pending refresh emits one NavigateToChat`() =
        runTest {
            viewModel = createViewModelWithRealResolver(EntitlementState.Checking)
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)
            seedSyncedProvidedDefault()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                viewModel.onCompleteOnboarding()
                assertTrue(viewModel.uiState.value.isSaving)

                fakeEntitlementPort.setEntitlementState(EntitlementState.Entitled())
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(fakeSettingsRepository.onboardingCompleted)
            assertFalse(viewModel.uiState.value.isSaving)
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
            seedSyncedProvidedDefault()

            viewModel.events.test {
                viewModel.onNextStep()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                assertTrue(fakeSetDefaultModel.calls.isEmpty())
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
            // Non-writing fake (ENC-1455 E10): hook left null, so the
            // seed assignment returns success but stays invisible in
            // the defaults flow until the port is seeded by hand below.
            val recordingSetDefault = FakeSetDefaultModelUseCase()
            viewModel = createViewModel(setDefaultModelUseCase = recordingSetDefault)
            driveEntitledToPlanStep()
            viewModel.onRefreshEntitlement()
            viewModel.onNextStep()
            advanceUntilIdle()
            viewModel.onNextStep()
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
                    recordingSetDefault.calls,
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

    // -------- ENC-1455: seeded-default visibility guarantee --------

    @Test
    @DisplayName("ENC1455-01 — Seed visibility timeout persists nothing and retry re-runs only the wait")
    fun `ENC1455-01 seed visibility timeout fails in place and retry succeeds`() =
        runTest {
            val recordingSetDefault = FakeSetDefaultModelUseCase()
            viewModel = createViewModel(setDefaultModelUseCase = recordingSetDefault)
            driveEntitledToCompletionStep()
            assertEquals(4, viewModel.uiState.value.currentStep)

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                expectNoEvents()
                val timedOut = viewModel.uiState.value
                assertFalse(timedOut.isSaving)
                assertEquals(PROVIDED_VISIBILITY_TIMEOUT_MESSAGE, timedOut.saveError)
                assertEquals(4, timedOut.currentStep)
                assertFalse(fakeSettingsRepository.onboardingCompleted)
                assertEquals(
                    listOf("onboarding.provided.visibilityTimeout"),
                    errorHandler.handledOperationNames,
                )
                assertEquals(
                    com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.RESOURCE_NOT_FOUND,
                    errorHandler.handledRequests.single().errorType,
                )

                // Retry: the assignment becomes visible; only the wait
                // re-runs, so no second seed assignment is recorded.
                fakeDefaultModelPort.seed(
                    DefaultModelAssignment.fromTarget(
                        ModelType.DEFAULT,
                        DefaultModelTarget.Provided("google/gemini-3-flash-preview"),
                    ),
                )
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(1, recordingSetDefault.calls.size)
            assertTrue(fakeSettingsRepository.onboardingCompleted)
            assertFalse(viewModel.uiState.value.isSaving)
            assertNull(viewModel.uiState.value.saveError)
        }

    @Test
    @DisplayName("ENC1455-02 — RESTORED visibility timeout fails in place and retry succeeds without seeding")
    fun `ENC1455-02 restored visibility timeout fails then retry navigates`() =
        runTest {
            viewModel = createViewModelWithFlowMode(OnboardingFlowMode.RESTORED)
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)

            viewModel.events.test {
                viewModel.onNextStep()
                advanceUntilIdle()

                expectNoEvents()
                val timedOut = viewModel.uiState.value
                assertFalse(timedOut.isSaving)
                assertEquals(PROVIDED_VISIBILITY_TIMEOUT_MESSAGE, timedOut.saveError)
                assertFalse(fakeSettingsRepository.onboardingCompleted)
                assertEquals(
                    listOf("onboarding.provided.restoredVisibilityTimeout"),
                    errorHandler.handledOperationNames,
                )

                seedSyncedProvidedDefault()
                viewModel.onNextStep()
                advanceUntilIdle()

                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(fakeSetDefaultModel.calls.isEmpty())
            assertTrue(fakeSettingsRepository.onboardingCompleted)
            assertFalse(viewModel.uiState.value.isSaving)
            assertNull(viewModel.uiState.value.saveError)
        }

    @Test
    @DisplayName("ENC1455-03 — Entitled completion with an empty roster fails without persisting")
    fun `ENC1455-03 empty roster completion does not persist or navigate`() =
        runTest {
            viewModel =
                createViewModel(
                    observeProvidedRoster =
                        ObserveProvidedRosterUseCase(
                            FakeProvidedCatalogPort(initialRoster = emptyList()),
                            FakeLiveProvidedCatalogPort(initialCatalog = emptyList()),
                        ),
                )
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()

                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            val state = viewModel.uiState.value
            assertFalse(state.isSaving)
            assertEquals("Failed to set up Enclave Cloud", state.saveError)
            assertFalse(fakeSettingsRepository.onboardingCompleted)
            assertTrue(fakeSetDefaultModel.calls.isEmpty())
        }

    @Test
    @DisplayName("ENC1455-04 — Throwing visibility wait clears saving, shows failure, and does not navigate")
    fun `ENC1455-04 throwing wait fails completion in place`() =
        runTest {
            val throwingDefaults =
                object : com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase {
                    override fun invoke(): kotlinx.coroutines.flow.Flow<List<DefaultModelAssignment>> =
                        kotlinx.coroutines.flow.flow { throw IOException("defaults gone") }
                }
            fakeResolveFlowMode.mode = OnboardingFlowMode.RESTORED
            viewModel = createViewModel(getDefaultModelsUseCase = throwingDefaults)
            advanceUntilIdle()
            viewModel.onAgeConfirmedChange(true)
            viewModel.onTosAcceptedChange(true)

            viewModel.events.test {
                viewModel.onNextStep()
                advanceUntilIdle()

                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            val state = viewModel.uiState.value
            assertFalse(state.isSaving)
            assertEquals(COMPLETION_FAILURE_MESSAGE, state.saveError)
            assertFalse(fakeSettingsRepository.onboardingCompleted)
            assertEquals(listOf("onboarding.completion"), errorHandler.handledOperationNames)
            assertTrue(errorHandler.handledThrowables.single() is IOException)
        }

    @Test
    @DisplayName("ENC1455-05 — Entitlement revoked during the visibility wait fails closed before persist")
    fun `ENC1455-05 revocation during wait blocks persist`() =
        runTest {
            val recordingSetDefault = FakeSetDefaultModelUseCase()
            viewModel = createViewModel(setDefaultModelUseCase = recordingSetDefault)
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                runCurrent()
                assertTrue(viewModel.uiState.value.isSaving)
                assertEquals(1, recordingSetDefault.calls.size)

                fakeEntitlementPort.setEntitlementState(EntitlementState.NotEntitled)
                runCurrent()
                assertEquals(OnboardingPlanUi.NOT_ENTITLED, viewModel.uiState.value.planState)

                seedSyncedProvidedDefault()
                advanceUntilIdle()

                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            val state = viewModel.uiState.value
            assertFalse(state.isSaving)
            assertEquals("Enclave Cloud subscription required", state.saveError)
            assertFalse(fakeSettingsRepository.onboardingCompleted)
        }

    @Test
    @DisplayName("ENC1455-06 — Retry timeout clears the pending wait so the next tap re-seeds")
    fun `ENC1455-06 retry timeout then fresh tap re-seeds and succeeds`() =
        runTest {
            val recordingSetDefault = FakeSetDefaultModelUseCase()
            viewModel = createViewModel(setDefaultModelUseCase = recordingSetDefault)
            driveEntitledToCompletionStep()

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()
                expectNoEvents()
                assertEquals(1, recordingSetDefault.calls.size)
                assertFalse(fakeSettingsRepository.onboardingCompleted)

                // Wait-only retry times out again: pending is dropped.
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()
                expectNoEvents()
                assertEquals(1, recordingSetDefault.calls.size)
                assertEquals(PROVIDED_VISIBILITY_TIMEOUT_MESSAGE, viewModel.uiState.value.saveError)

                // Next tap runs the full pick/seed path again.
                viewModel.onCompleteOnboarding()
                runCurrent()
                assertEquals(2, recordingSetDefault.calls.size)

                seedSyncedProvidedDefault()
                advanceUntilIdle()
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(fakeSettingsRepository.onboardingCompleted)
            assertFalse(viewModel.uiState.value.isSaving)
        }

    @Test
    @DisplayName("ENC1455-07 — Deferred-save failure on retry keeps the wait-only retry (no duplicate seed)")
    fun `ENC1455-07 deferred failure on retry retains pending wait`() =
        runTest {
            val recordingSetDefault = FakeSetDefaultModelUseCase()
            viewModel = createViewModel(setDefaultModelUseCase = recordingSetDefault)
            driveEntitledToMediaStep()

            viewModel.onTtsAssetFieldChange(
                TtsProviderAssetUi(
                    displayName = "Fal TTS",
                    provider = ApiProviderUi.FAL,
                    voiceName = "Wise_Woman",
                ),
            )
            viewModel.onTtsApiKeyChanged("fal-key")
            viewModel.onTtsProviderConfirmed()
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isTtsConfigured)

            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(4, viewModel.uiState.value.currentStep)

            viewModel.events.test {
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()
                expectNoEvents()
                assertEquals(1, recordingSetDefault.calls.size)
                assertTrue(fakeTtsRepository.savedCalls.isEmpty())

                // Retry: wait passes, then the FAL deferred save fails.
                seedSyncedProvidedDefault()
                viewModel.onCompleteOnboarding()
                advanceUntilIdle()
                expectNoEvents()
                assertEquals("Failed to save TTS provider", viewModel.uiState.value.saveError)
                assertFalse(fakeSettingsRepository.onboardingCompleted)
                assertEquals(1, recordingSetDefault.calls.size)

                // Fix the draft; retry stays wait-only (no re-seed).
                viewModel.onTtsAssetFieldChange(
                    TtsProviderAssetUi(
                        id = "tts-id",
                        displayName = "My TTS",
                        provider = ApiProviderUi.OPENAI,
                        voiceName = "voice",
                        credentialAlias = "openai",
                    ),
                )
                viewModel.onTtsApiKeyChanged("tts-key")
                viewModel.onTtsProviderConfirmed()
                advanceUntilIdle()

                viewModel.onCompleteOnboarding()
                advanceUntilIdle()
                assertEquals(OnboardingEvent.NavigateToChat, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(1, recordingSetDefault.calls.size)
            assertEquals(1, fakeTtsRepository.savedCalls.size)
            assertTrue(fakeSettingsRepository.onboardingCompleted)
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

    // -------- ENC-1453: unified checkout --------

    @Test
    @DisplayName("ENC1453-01 — Subscribe success emits the checkout URL exactly once")
    fun `ENC1453-01 subscribe success emits the checkout url as an event`() =
        runTest {
            val stepBefore = viewModel.uiState.value.currentStep
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                assertEquals(FakeCheckoutSessionPort.DEFAULT_CHECKOUT_URL, awaitItem())
                advanceUntilIdle()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertNull(viewModel.uiState.value.checkoutErrorMessage)
            assertEquals(stepBefore, viewModel.uiState.value.currentStep)
            assertEquals(1, fakeCheckoutPort.callCount)
        }

    @Test
    @DisplayName("ENC1453-02 — Subscribe failure shows the no-charge error and stays put")
    fun `ENC1453-02 subscribe failure shows an error and does not navigate`() =
        runTest {
            fakeCheckoutPort.shouldFail = true
            val stepBefore = viewModel.uiState.value.currentStep
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                advanceUntilIdle()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertEquals(
                "Could not start checkout. No charge was made. Please try again.",
                viewModel.uiState.value.checkoutErrorMessage,
            )
            assertEquals(stepBefore, viewModel.uiState.value.currentStep)
        }

    @Test
    @DisplayName("ENC1453-03 — A throwing checkout use case surfaces the same no-charge error")
    fun `ENC1453-03 subscribe throwing use case shows an error instead of crashing`() =
        runTest {
            val throwingPort =
                object : CheckoutSessionPort {
                    override suspend fun createCheckoutUrl(): Result<String> =
                        throw IllegalStateException("boom")
                }
            viewModel = createViewModel(startCheckoutSessionUseCase = StartCheckoutSessionUseCase(throwingPort))
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                advanceUntilIdle()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(viewModel.uiState.value.isStartingCheckout)
            assertEquals(
                "Could not start checkout. No charge was made. Please try again.",
                viewModel.uiState.value.checkoutErrorMessage,
            )
            assertEquals(listOf("boom"), errorHandler.handledThrowables.map { it.message })
            assertEquals("onboarding.checkout.start", errorHandler.handledOperationNames.single())
        }

    @Test
    @DisplayName("ENC1453-04 — Second Subscribe tap during an in-flight request is ignored")
    fun `ENC1453-04 double tap subscribe invokes the use case once`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            fakeCheckoutPort.gate = gate
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                viewModel.onSubscribeClick()
                assertEquals(1, fakeCheckoutPort.callCount)
                assertTrue(viewModel.uiState.value.isStartingCheckout)
                gate.complete(Unit)
                assertEquals(FakeCheckoutSessionPort.DEFAULT_CHECKOUT_URL, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(1, fakeCheckoutPort.callCount)
        }

    @Test
    @DisplayName("ENC1453-05 — Resume after checkout launch retries entitlement exactly once")
    fun `ENC1453-05 resume after checkout triggers entitlement retry once`() =
        runTest {
            advanceUntilIdle()
            val retriesBefore = fakeEntitlementPort.retryCount
            viewModel.onResume()
            assertEquals(retriesBefore, fakeEntitlementPort.retryCount)

            viewModel.onSubscribeClick()
            advanceUntilIdle()
            viewModel.onResume()
            assertEquals(retriesBefore + 1, fakeEntitlementPort.retryCount)
            viewModel.onResume()
            assertEquals(retriesBefore + 1, fakeEntitlementPort.retryCount)
        }

    @Test
    @DisplayName("ENC1453-06 — Checkout open failure shows its error and clears the pending resume retry")
    fun `ENC1453-06 checkout open failure shows an error and suppresses resume retry`() =
        runTest {
            advanceUntilIdle()
            viewModel.onSubscribeClick()
            advanceUntilIdle()
            viewModel.onCheckoutOpenFailed()
            assertEquals(
                "Could not open checkout. No charge was made. Please try again.",
                viewModel.uiState.value.checkoutErrorMessage,
            )
            val retriesBefore = fakeEntitlementPort.retryCount
            viewModel.onResume()
            assertEquals(retriesBefore, fakeEntitlementPort.retryCount)
        }

    @Test
    @DisplayName("ENC1453-07 — Error entitlement on the media step routes back to plan")
    fun `ENC1453-07 error on media routes back to plan step`() =
        runTest {
            driveEntitledToMediaStep()
            assertEquals(OnboardingViewModel.MEDIA_STEP, viewModel.uiState.value.currentStep)

            fakeEntitlementPort.setEntitlementState(EntitlementState.Error)
            advanceUntilIdle()
            assertEquals(OnboardingPlanUi.ERROR, viewModel.uiState.value.planState)
            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)

            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)
            assertFalse(fakeSettingsRepository.onboardingCompleted)
        }

    @Test
    @DisplayName("ENC1453-08 — Subscribe success landing after BACK does not open checkout")
    fun `ENC1453-08 stale subscribe success after leaving plan step emits no url`() =
        runTest {
            driveNotEntitledToPlanStep()
            val gate = CompletableDeferred<Unit>()
            fakeCheckoutPort.gate = gate
            viewModel.checkoutUrlEvents.test {
                viewModel.onSubscribeClick()
                assertTrue(viewModel.uiState.value.isStartingCheckout)
                assertEquals(1, fakeCheckoutPort.callCount)

                viewModel.onPreviousStep()
                assertEquals(OnboardingViewModel.SIGN_IN_STEP, viewModel.uiState.value.currentStep)
                assertFalse(viewModel.uiState.value.isStartingCheckout)
                assertNull(viewModel.uiState.value.checkoutErrorMessage)

                gate.complete(Unit)
                advanceUntilIdle()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            val retriesBefore = fakeEntitlementPort.retryCount
            viewModel.onResume()
            assertEquals(retriesBefore, fakeEntitlementPort.retryCount)
        }

    @Test
    @DisplayName("ENC1453-09 — Checkout error clears on BACK and on a non-NOT_ENTITLED plan reading")
    fun `ENC1453-09 checkout error clears when leaving plan step and when entitled`() =
        runTest {
            driveNotEntitledToPlanStep()
            fakeCheckoutPort.shouldFail = true

            viewModel.onSubscribeClick()
            advanceUntilIdle()
            assertEquals(
                "Could not start checkout. No charge was made. Please try again.",
                viewModel.uiState.value.checkoutErrorMessage,
            )

            viewModel.onPreviousStep()
            assertEquals(OnboardingViewModel.SIGN_IN_STEP, viewModel.uiState.value.currentStep)
            assertNull(viewModel.uiState.value.checkoutErrorMessage)

            viewModel.onNextStep()
            advanceUntilIdle()
            assertEquals(OnboardingViewModel.PLAN_STEP, viewModel.uiState.value.currentStep)

            viewModel.onSubscribeClick()
            advanceUntilIdle()
            assertEquals(
                "Could not start checkout. No charge was made. Please try again.",
                viewModel.uiState.value.checkoutErrorMessage,
            )

            fakeEntitlementPort.setEntitlementState(EntitlementState.Entitled())
            advanceUntilIdle()
            assertEquals(OnboardingPlanUi.ENTITLED, viewModel.uiState.value.planState)
            assertNull(viewModel.uiState.value.checkoutErrorMessage)
        }

}
