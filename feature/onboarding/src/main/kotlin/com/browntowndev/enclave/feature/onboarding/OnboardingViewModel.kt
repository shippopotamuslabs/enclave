package com.browntowndev.enclave.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.application.usecase.onboarding.CompleteOnboardingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ConfirmAgeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SetAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.onboarding.BulkAssignApiProviderUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SkipOnboardingOptionalSetupUseCase
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveTtsProviderUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.filterDiscoveredModels
import com.browntowndev.enclave.core.ui.component.byok.withClearedProviderFilters
import com.browntowndev.enclave.core.ui.component.byok.withProviderFilterToggled
import com.browntowndev.enclave.core.ui.component.byok.withSearchQuery
import com.browntowndev.enclave.core.ui.component.byok.withSortOption
import com.browntowndev.enclave.core.ui.component.byok.freshApiPresetDraft
import com.browntowndev.enclave.core.ui.component.assignment.normalizeFromDiscoveredModels
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.application.usecase.settings.TestApiProviderConnectionUseCase
import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy

@HiltViewModel
class OnboardingViewModel
    @Inject
    constructor(
        private val completionDeps: OnboardingCompletionDeps,
        private val discoveryDeps: OnboardingDiscoveryDeps,
        private val connectionDeps: OnboardingConnectionDeps,
        private val accountDeps: OnboardingAccountDeps,
        internal val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private val confirmAge: ConfirmAgeUseCase
            get() = completionDeps.confirmAge
        private val setAutomaticErrorTracking: SetAutomaticErrorTrackingUseCase
            get() = completionDeps.setAutomaticErrorTracking
        private val completeOnboarding: CompleteOnboardingUseCase
            get() = completionDeps.completeOnboarding
        private val bulkAssignApiProviderUseCase: BulkAssignApiProviderUseCase
            get() = completionDeps.bulkAssignApiProviderUseCase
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
        private val skipOnboardingOptionalSetup: SkipOnboardingOptionalSetupUseCase
            get() = discoveryDeps.skipOnboardingOptionalSetup
        private val observeProvidedRoster: com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
            get() = discoveryDeps.observeProvidedRoster
        internal val testApiProviderConnectionUseCase: TestApiProviderConnectionUseCase
            get() = connectionDeps.testApiProviderConnectionUseCase
        internal val applyApiModelMetadataDefaultsUseCase: ApplyApiModelMetadataDefaultsUseCase
            get() = connectionDeps.applyApiModelMetadataDefaultsUseCase
        private val fetchApiProviderModelDetailUseCase: FetchApiProviderModelDetailUseCase
            get() = connectionDeps.fetchApiProviderModelDetailUseCase
        internal val loginWithGoogleUseCase: com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
            get() = accountDeps.loginWithGoogleUseCase
        internal val recordAccountPresenceChoiceUseCase:
            com.browntowndev.enclave.application.usecase.auth.RecordAccountPresenceChoiceUseCase
            get() = accountDeps.recordAccountPresenceChoiceUseCase
        internal val observeEntitlementStateUseCase: com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
            get() = accountDeps.observeEntitlementStateUseCase
        internal val retryEntitlementCheckUseCase: com.browntowndev.enclave.application.usecase.security.RetryEntitlementCheckUseCase
            get() = accountDeps.retryEntitlementCheckUseCase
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
                bulkAssignApiProviderUseCase = bulkAssignApiProviderUseCase,
                saveTtsProviderUseCase = saveTtsProviderUseCase,
                setDefaultModelUseCase = setDefaultModelUseCase,
                getDefaultModelsUseCase = getDefaultModelsUseCase,
                resolveOnboardingFlowModeUseCase = resolveOnboardingFlowModeUseCase,
                skipOnboardingOptionalSetup = skipOnboardingOptionalSetup,
                mediaCoordinator = mediaCoordinator,
                observeProvidedRoster = observeProvidedRoster,
                seedEnabledModels = discoveryDeps.seedEnabledModels,
                observeEnabledModels = discoveryDeps.observeEnabledModels,
                setModelEnabled = discoveryDeps.setModelEnabled,
                errorHandler = errorHandler,
                currentPlanUi = { _uiState.value.planState },
            )

        // Bumped on every discovery launch and whenever provider/key/baseUrl inputs
        // change mid-flight, so stale discovery completions are discarded.
        internal var discoveryGeneration = 0

        // Bumped on every plan-refresh tap, so a timeout scheduled by an
        // earlier tap cannot clear a later tap's spinner (ENC-588).
        internal var planRefreshGeneration = 0

        internal var planRefreshTimeoutJob: Job? = null

        internal val accountCoordinator =
            OnboardingAccountCoordinator(
                scope = viewModelScope,
                uiState = _uiState,
                observeEntitlementStateUseCase = observeEntitlementStateUseCase,
            )

        init {
            viewModelScope.launch {
                completionCoordinator.refreshFlowMode()
            }
        }


        fun onPreviousStep() {
            val step = _uiState.value.currentStep
            if (step > 0) {
                _uiState.update { it.copy(currentStep = step - 1) }
            }
        }

        fun onSkipMedia() {
            _uiState.update { it.copy(currentStep = COMPLETION_STEP) }
        }

        fun onTtsProviderConfirmed() {
            _uiState.update { it.copy(isTtsConfigured = true) }
        }

        fun onFetchTtsModels() {
            launchFetchTtsModels(viewModelScope, _uiState, discoverApiModelsUseCase, errorHandler)
        }

        fun onUpdateTtsModelSearchQuery(query: String) {
            _uiState.update {
                it.copy(
                    ttsDiscovery = it.ttsDiscovery.withSearchQuery(query, requireChatCapability = false),
                )
            }
        }

        fun onToggleTtsModelProviderFilter(providerName: String) {
            _uiState.update {
                it.copy(
                    ttsDiscovery =
                        it.ttsDiscovery.withProviderFilterToggled(
                            providerName,
                            requireChatCapability = false,
                        ),
                )
            }
        }

        fun onClearTtsModelProviderFilters() {
            _uiState.update {
                it.copy(
                    ttsDiscovery = it.ttsDiscovery.withClearedProviderFilters(requireChatCapability = false),
                )
            }
        }

        fun onUpdateTtsModelSortOption(sortOption: ModelSortOption) {
            _uiState.update {
                it.copy(
                    ttsDiscovery = it.ttsDiscovery.withSortOption(sortOption, requireChatCapability = false),
                )
            }
        }

        fun onCompleteOnboarding() {
            completionCoordinator.complete()
        }

    }

internal data class IsStaleDiscoveryArgs(
    val state: OnboardingUiState,
    val generation: Int,
    val currentGeneration: Int,
    val providerUi: ApiProviderUi,
    val apiKeyAtLaunch: String,
    val baseUrlAtLaunch: String?,
)

/**
 * A discovery completion is stale when a newer launch or a
 * provider/key/baseUrl change superseded it ([generation] !=
 * [currentGeneration]), or when the current inputs no longer match the
 * launch fingerprint. Top-level so the ViewModel stays under the
 * TooManyFunctions threshold after the ENC-723 discovery-guard helpers
 * merged onto the ENC-724 handlers.
 */
internal fun isStaleDiscovery(
    isStaleDiscoveryArgs: IsStaleDiscoveryArgs,
): Boolean {
    return isStaleDiscoveryArgs.generation != isStaleDiscoveryArgs.currentGeneration ||
        !isStaleDiscoveryArgs.state.hasSelectedProvider ||
        isStaleDiscoveryArgs.state.apiModelAssetDraft.provider != isStaleDiscoveryArgs.providerUi ||
        isStaleDiscoveryArgs.state.apiKey != isStaleDiscoveryArgs.apiKeyAtLaunch ||
        isStaleDiscoveryArgs.state.apiModelAssetDraft.baseUrl != isStaleDiscoveryArgs.baseUrlAtLaunch
}

/**
 * Shared reset for provider changes: fresh preset/discovery drafts, empty-model
 * parameter support (invoked here in the ViewModel), idle connection status,
 * and cleared key/error. [asset] already carries the switched provider/baseUrl.
 */
internal fun resetByokDraftsForProvider(
    state: OnboardingUiState,
    asset: ApiModelAssetUi,
    applyApiModelMetadataDefaultsUseCase: ApplyApiModelMetadataDefaultsUseCase,
): OnboardingUiState =
    state.copy(
        hasSelectedProvider = true,
        apiModelAssetDraft = asset,
        apiModelPresetDraft = freshApiPresetDraft(asset.provider),
        apiModelDiscovery = ApiModelDiscoveryUiState(),
        apiModelParameterSupport =
            applyApiModelMetadataDefaultsUseCase
                .parameterSupport(provider = asset.provider.toDomain(), modelId = "")
                .toUi(),
        connectionTestStatus = ApiConnectionTestStatus.IDLE,
        apiKey = "",
        discoveryError = null,
    )

internal fun applyConfigChange(
    config: ApiModelConfigUi,
    uiState: MutableStateFlow<OnboardingUiState>,
    applyApiModelMetadataDefaultsUseCase: ApplyApiModelMetadataDefaultsUseCase,
) {
    uiState.update { state ->
        val modelChanged = config.modelId != state.apiModelPresetDraft.modelId
        val normalized =
            if (modelChanged) {
                config.copy(isFreshPreset = false).normalizeFromDiscoveredModels(state.apiModelDiscovery.models)
            } else {
                config.copy(isFreshPreset = false)
            }
        val updated = if (modelChanged) applyMetadataDefaults(normalized, state, applyApiModelMetadataDefaultsUseCase) else normalized
        state.copy(
            apiModelPresetDraft = updated,
            apiModelParameterSupport =
                applyApiModelMetadataDefaultsUseCase
                    .parameterSupport(provider = state.apiModelAssetDraft.provider.toDomain(), modelId = updated.modelId)
                    .toUi(),
        )
    }
}

internal fun applyMetadataDefaults(
    preset: ApiModelConfigUi,
    state: OnboardingUiState,
    applyApiModelMetadataDefaultsUseCase: ApplyApiModelMetadataDefaultsUseCase,
): ApiModelConfigUi {
    val provider = state.apiModelAssetDraft.provider.toDomain()
    val discovered = state.apiModelDiscovery.models.find { it.modelId == preset.modelId }
    val defaults =
        applyApiModelMetadataDefaultsUseCase(
            provider = provider,
            modelId = preset.modelId,
            currentReasoningEffort = preset.reasoningEffort?.toDomain(),
            currentMaxTokens = preset.maxTokens.toIntOrNull(),
            currentContextWindow = preset.contextWindow.toIntOrNull(),
            discoveredModel = discovered?.toDomain(),
        )
    return preset.copy(
        reasoningEffort = defaults.reasoningEffort?.toAssignmentUi(),
        maxTokens = defaults.maxTokens?.toString() ?: preset.maxTokens,
        contextWindow = defaults.contextWindow?.toString() ?: preset.contextWindow,
    )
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

internal data class ApiDiscoveryLaunch(
    val generation: Int,
    val providerUi: ApiProviderUi,
    val apiKeyAtLaunch: String,
    val baseUrlAtLaunch: String?,
)

internal fun apiDiscoverySuccessState(
    current: OnboardingUiState,
    launch: ApiDiscoveryLaunch,
    currentGeneration: Int,
    models: List<com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi>,
    isTruncated: Boolean,
): OnboardingUiState {
    if (
        isStaleDiscovery(
            isStaleDiscoveryArgs = IsStaleDiscoveryArgs(
                state = current,
                generation = launch.generation,
                currentGeneration = currentGeneration,
                providerUi = launch.providerUi,
                apiKeyAtLaunch = launch.apiKeyAtLaunch,
                baseUrlAtLaunch = launch.baseUrlAtLaunch,
            ),
        )
    ) {
        return current
    }
    return current.copy(
        apiModelDiscovery =
            current.apiModelDiscovery.copy(
                models = models,
                filteredModels = filterDiscoveredModels(models, current.apiModelDiscovery),
                isLoading = false,
                isTruncated = isTruncated,
            ),
        apiModelPresetDraft = current.apiModelPresetDraft.normalizeFromDiscoveredModels(models),
        discoveryError = null,
    )
}

internal fun apiDiscoveryFailureState(
    current: OnboardingUiState,
    launch: ApiDiscoveryLaunch,
    currentGeneration: Int,
): OnboardingUiState {
    if (
        isStaleDiscovery(
            isStaleDiscoveryArgs = IsStaleDiscoveryArgs(
                state = current,
                generation = launch.generation,
                currentGeneration = currentGeneration,
                providerUi = launch.providerUi,
                apiKeyAtLaunch = launch.apiKeyAtLaunch,
                baseUrlAtLaunch = launch.baseUrlAtLaunch,
            ),
        )
    ) {
        return current
    }
    return current.copy(
        apiModelDiscovery = current.apiModelDiscovery.copy(isLoading = false),
        discoveryError = "Model discovery failed",
    )
}
