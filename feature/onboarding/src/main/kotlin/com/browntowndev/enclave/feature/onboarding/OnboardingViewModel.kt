package com.browntowndev.enclave.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.onboarding.CompleteOnboardingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ConfirmAgeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SetAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveTtsProviderUseCase
import com.browntowndev.enclave.core.ui.checkout.CheckoutCoordinator
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.core.ui.component.byok.filterDiscoveredModels
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel
    @Inject
    constructor(
        private val completionDeps: OnboardingCompletionDeps,
        private val discoveryDeps: OnboardingDiscoveryDeps,
        private val fetchApiProviderModelDetailUseCase: FetchApiProviderModelDetailUseCase,
        private val accountDeps: OnboardingAccountDeps,
        internal val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private val confirmAge: ConfirmAgeUseCase
            get() = completionDeps.confirmAge
        private val setAutomaticErrorTracking: SetAutomaticErrorTrackingUseCase
            get() = completionDeps.setAutomaticErrorTracking
        private val completeOnboarding: CompleteOnboardingUseCase
            get() = completionDeps.completeOnboarding
        private val saveTtsProviderUseCase: SaveTtsProviderUseCase
            get() = completionDeps.saveTtsProviderUseCase
        internal val discoverApiModelsUseCase: DiscoverApiModelsUseCase
            get() = discoveryDeps.discoverApiModelsUseCase
        private val saveMediaProviderUseCase: SaveMediaProviderUseCase
            get() = discoveryDeps.saveMediaProviderUseCase
        private val setDefaultModelUseCase: SetDefaultModelUseCase
            get() = discoveryDeps.setDefaultModelUseCase
        private val getDefaultModelsUseCase: com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
            get() = discoveryDeps.getDefaultModelsUseCase
        private val resolveOnboardingFlowModeUseCase: ResolveOnboardingFlowModeUseCase
            get() = discoveryDeps.resolveOnboardingFlowModeUseCase
        private val observeProvidedRoster: com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
            get() = discoveryDeps.observeProvidedRoster
        internal val loginWithGoogleUseCase: com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
            get() = accountDeps.loginWithGoogleUseCase
        internal val observeEntitlementStateUseCase: com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
            get() = accountDeps.observeEntitlementStateUseCase
        internal val retryEntitlementCheckUseCase: com.browntowndev.enclave.application.usecase.security.RetryEntitlementCheckUseCase
            get() = accountDeps.retryEntitlementCheckUseCase
        internal val startCheckoutSessionUseCase: com.browntowndev.enclave.application.usecase.billing.StartCheckoutSessionUseCase
            get() = accountDeps.startCheckoutSessionUseCase
        internal val vmScope: CoroutineScope
            get() = viewModelScope

        companion object {
            const val SIGN_IN_STEP = 1
            const val PLAN_STEP = 2
            const val MEDIA_STEP = 3
            const val COMPLETION_STEP = 4
            const val AGE_GATE_CONTENT_DESCRIPTION = "I confirm I am 18 or older"
            const val AUTOMATIC_ERROR_TRACKING_CONTENT_DESCRIPTION = "Allow automatic error and crash reporting"
        }

        private val _uiState = MutableStateFlow(OnboardingUiState())
        val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

        internal fun mutableUiStateFlow(): MutableStateFlow<OnboardingUiState> = _uiState

        private val _events = Channel<OnboardingEvent>(Channel.BUFFERED)
        val events = _events.receiveAsFlow()

        // ENC-1375: shared checkout session (ENC-1453 semantics); leaving
        // the plan step invalidates via onPreviousStep so a late success
        // cannot open the browser off-step.
        internal val checkoutCoordinator =
            CheckoutCoordinator(
                scope = viewModelScope,
                startCheckout = { startCheckoutSessionUseCase() },
                retryEntitlement = { retryEntitlementCheckUseCase() },
                applyCheckoutState = { starting, error ->
                    _uiState.update {
                        it.copy(isStartingCheckout = starting, checkoutErrorMessage = error)
                    }
                },
                onStartException = { e ->
                    errorHandler.handleOnboardingFailure(
                        operationName = "onboarding.checkout.start",
                        userMessage = "",
                        cause = e,
                        devMessage = "onboarding_checkout_start_failed",
                    )
                },
            )

        val checkoutUrlEvents: kotlinx.coroutines.flow.Flow<String>
            get() = checkoutCoordinator.checkoutUrlEvents

        internal val mediaCoordinator =
            OnboardingMediaCoordinator(
                scope = viewModelScope,
                uiState = _uiState,
                discoverApiModelsUseCase = discoverApiModelsUseCase,
                fetchApiProviderModelDetailUseCase = fetchApiProviderModelDetailUseCase,
                saveMediaProviderUseCase = saveMediaProviderUseCase,
                setDefaultModelUseCase = setDefaultModelUseCase,
                errorHandler = errorHandler,
            )

        private val completionCoordinator =
            OnboardingCompletionCoordinator(
                uiState = _uiState,
                events = _events,
                scope = viewModelScope,
                confirmAge = confirmAge,
                setAutomaticErrorTracking = setAutomaticErrorTracking,
                completeOnboarding = completeOnboarding,
                saveTtsProviderUseCase = saveTtsProviderUseCase,
                setDefaultModelUseCase = setDefaultModelUseCase,
                getDefaultModelsUseCase = getDefaultModelsUseCase,
                resolveOnboardingFlowModeUseCase = resolveOnboardingFlowModeUseCase,
                mediaCoordinator = mediaCoordinator,
                observeProvidedRoster = observeProvidedRoster,
                seedEnabledModels = discoveryDeps.seedEnabledModels,
                observeEnabledModels = discoveryDeps.observeEnabledModels,
                setModelEnabled = discoveryDeps.setModelEnabled,
                errorHandler = errorHandler,
                currentPlanUi = { _uiState.value.planState },
            )

        internal val ttsCoordinator =
            OnboardingTtsCoordinator(
                scope = viewModelScope,
                uiState = _uiState,
                discoverApiModelsUseCase = discoverApiModelsUseCase,
                errorHandler = errorHandler,
            )

        internal val termsCoordinator =
            OnboardingTermsCoordinator(
                uiState = _uiState,
                onCompleteOnboarding = { completionCoordinator.complete() },
            )

        // Bumped on every plan-refresh tap, so a timeout scheduled by an
        // earlier tap cannot clear a later tap's spinner (ENC-588).
        internal var planRefreshGeneration = 0

        internal var planRefreshTimeoutJob: Job? = null

        internal val accountCoordinator =
            OnboardingAccountCoordinator(
                scope = viewModelScope,
                uiState = _uiState,
                observeEntitlementStateUseCase = observeEntitlementStateUseCase,
                refreshFlowMode = { completionCoordinator.refreshFlowMode() },
            )

        init {
            viewModelScope.launch {
                completionCoordinator.refreshFlowMode()
            }
        }

        fun onSubscribeClick() = checkoutCoordinator.subscribe()

        fun onCheckoutOpenFailed() = checkoutCoordinator.onCheckoutOpenFailed()

        fun onResume() = checkoutCoordinator.onResume()

        fun onPreviousStep() {
            val step = _uiState.value.currentStep
            if (step == PLAN_STEP) {
                checkoutCoordinator.invalidate()
            }
            if (step > 0) {
                _uiState.update { it.copy(currentStep = step - 1) }
            }
        }

        fun onCompleteOnboarding() {
            completionCoordinator.complete()
        }
    }

internal fun launchFetchTtsModels(
    scope: CoroutineScope,
    uiState: MutableStateFlow<OnboardingUiState>,
    discoverApiModelsUseCase: DiscoverApiModelsUseCase,
    errorHandler: ViewModelErrorHandler,
) {
    val state = uiState.value
    val draft = state.ttsProviderAssetDraft
    val credentialAlias = draft.credentialAlias.takeIf { it.isNotBlank() }
    if (state.ttsApiKey.isBlank() && credentialAlias == null) return
    val provider = draft.provider.toDomain()
    // Shared domain candidacy; other providers keep any non-blank
    // selected id (capability unknown for a bare id), as before.
    val selectedModelId =
        draft.modelName
            ?.takeIf { it.isNotBlank() }
            ?.takeIf { modelId ->
                ApiProviderModelPolicy.isTtsModelCandidate(
                    provider,
                    modelId,
                    isAudioGenerationCapable = true,
                )
            }
    val providerAtLaunch = draft.provider
    val baseUrlAtLaunch = draft.baseUrl
    uiState.update {
        it.copy(
            ttsDiscovery = it.ttsDiscovery.copy(isLoading = true),
            ttsDiscoveryError = null,
        )
    }
    scope.launch {
        try {
            val result =
                discoverApiModelsUseCase(
                    ApiModelDiscoveryRequest(
                        provider = provider,
                        currentApiKey = state.ttsApiKey,
                        credentialAlias = credentialAlias,
                        baseUrl = draft.baseUrl,
                        selectedModelId = selectedModelId,
                    ),
                )
            val models =
                ApiProviderModelPolicy.filterTtsModels(result.models, provider).map { it.toUi() }
            uiState.update { current ->
                ttsDiscoverySuccessState(current, providerAtLaunch, baseUrlAtLaunch, models, result.isTruncated)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorHandler.handleOnboardingFailure(
                operationName = "onboarding.tts.discovery",
                userMessage = "",
                cause = e,
                devMessage = "onboarding_tts_discovery_failed",
            )
            uiState.update { current ->
                ttsDiscoveryFailureState(current, providerAtLaunch, baseUrlAtLaunch)
            }
        }
    }
}

internal fun ttsDiscoveryScopeCurrent(
    current: OnboardingUiState,
    providerAtLaunch: ApiProviderUi,
    baseUrlAtLaunch: String?,
): Boolean {
    val draft = current.ttsProviderAssetDraft
    return draft.provider == providerAtLaunch && draft.baseUrl == baseUrlAtLaunch
}

internal fun ttsDiscoverySuccessState(
    current: OnboardingUiState,
    providerAtLaunch: ApiProviderUi,
    baseUrlAtLaunch: String?,
    models: List<com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi>,
    isTruncated: Boolean,
): OnboardingUiState {
    if (!ttsDiscoveryScopeCurrent(current, providerAtLaunch, baseUrlAtLaunch)) {
        return current
    }
    return current.copy(
        ttsDiscovery =
            current.ttsDiscovery.copy(
                models = models,
                filteredModels =
                    filterDiscoveredModels(
                        models,
                        current.ttsDiscovery,
                        requireChatCapability = false,
                    ),
                isLoading = false,
                isTruncated = isTruncated,
            ),
    )
}

internal fun ttsDiscoveryFailureState(
    current: OnboardingUiState,
    providerAtLaunch: ApiProviderUi,
    baseUrlAtLaunch: String?,
): OnboardingUiState {
    if (!ttsDiscoveryScopeCurrent(current, providerAtLaunch, baseUrlAtLaunch)) {
        return current
    }
    return current.copy(
        ttsDiscovery = current.ttsDiscovery.copy(isLoading = false),
        ttsDiscoveryError = "TTS model discovery failed",
    )
}
