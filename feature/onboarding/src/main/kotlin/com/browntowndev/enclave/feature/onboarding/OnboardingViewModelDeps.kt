package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
import com.browntowndev.enclave.application.usecase.auth.RecordAccountPresenceChoiceUseCase
import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.onboarding.BulkAssignApiProviderUseCase
import com.browntowndev.enclave.application.usecase.onboarding.CompleteOnboardingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ConfirmAgeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SetAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SkipOnboardingOptionalSetupUseCase
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.security.RetryEntitlementCheckUseCase
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveTtsProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.SeedEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SetModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.TestApiProviderConnectionUseCase
import javax.inject.Inject

/**
 * Completion use cases for [OnboardingViewModel]. Grouped so the ViewModel
 * stays under the constructor-parameter threshold (ENC-943).
 */
class OnboardingCompletionDeps
    @Inject
    constructor(
        val confirmAge: ConfirmAgeUseCase,
        val setAutomaticErrorTracking: SetAutomaticErrorTrackingUseCase,
        val completeOnboarding: CompleteOnboardingUseCase,
        val bulkAssignApiProviderUseCase: BulkAssignApiProviderUseCase,
        val saveTtsProviderUseCase: SaveTtsProviderUseCase,
    )

/** Discovery/default-model use cases for [OnboardingViewModel] (ENC-943 grouping). */
class OnboardingDiscoveryDeps
    // ENC-1438 (LongParameterList, 10 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        val discoverApiModelsUseCase: DiscoverApiModelsUseCase,
        val saveMediaProviderUseCase: SaveMediaProviderUseCase,
        val setDefaultModelUseCase: SetDefaultModelUseCase,
        val getDefaultModelsUseCase: GetDefaultModelsUseCase,
        val resolveOnboardingFlowModeUseCase: ResolveOnboardingFlowModeUseCase,
        val skipOnboardingOptionalSetup: SkipOnboardingOptionalSetupUseCase,
        val observeProvidedRoster: ObserveProvidedRosterUseCase,
        val seedEnabledModels: SeedEnabledModelsUseCase,
        val observeEnabledModels: ObserveEnabledModelsUseCase,
        val setModelEnabled: SetModelEnabledUseCase,
    )

/** Sign-in and Enclave Cloud plan use cases for [OnboardingViewModel] (ENC-588). */
class OnboardingAccountDeps
    @Inject
    constructor(
        val loginWithGoogleUseCase: LoginWithGoogleUseCase,
        val observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
        val retryEntitlementCheckUseCase: RetryEntitlementCheckUseCase,
        val recordAccountPresenceChoiceUseCase: RecordAccountPresenceChoiceUseCase,
    )

/** Connection-test use cases for [OnboardingViewModel] (ENC-943 grouping). */
class OnboardingConnectionDeps
    @Inject
    constructor(
        val testApiProviderConnectionUseCase: TestApiProviderConnectionUseCase,
        val applyApiModelMetadataDefaultsUseCase: ApplyApiModelMetadataDefaultsUseCase,
        val fetchApiProviderModelDetailUseCase: FetchApiProviderModelDetailUseCase,
    )
