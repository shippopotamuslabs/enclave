package com.browntowndev.enclave.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.usecase.onboarding.CompleteOnboardingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ConfirmAgeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SetAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.onboarding.BulkAssignApiProviderUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.MediaProviderDraft
import com.browntowndev.enclave.application.usecase.settings.SaveTtsProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.TtsProviderDraft
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.toApiPresetDraft
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.filterDiscoveredModels
import com.browntowndev.enclave.core.ui.component.byok.freshApiPresetDraft
import com.browntowndev.enclave.core.ui.component.byok.nextBaseUrlForProviderSwitch
import com.browntowndev.enclave.core.ui.component.assignment.normalizeFromDiscoveredModels
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.application.usecase.settings.TestApiProviderConnectionUseCase
import com.browntowndev.enclave.application.usecase.byok.FetchOpenRouterModelEndpointsUseCase
import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

@Suppress("TooManyFunctions", "LargeClass")
@HiltViewModel
class OnboardingViewModel
    @Inject
    constructor(
        private val confirmAge: ConfirmAgeUseCase,
        private val setAutomaticErrorTracking: SetAutomaticErrorTrackingUseCase,
        private val completeOnboarding: CompleteOnboardingUseCase,
        private val bulkAssignApiProviderUseCase: BulkAssignApiProviderUseCase,
        private val discoverApiModelsUseCase: DiscoverApiModelsUseCase,
        private val saveTtsProviderUseCase: SaveTtsProviderUseCase,
        private val saveMediaProviderUseCase: SaveMediaProviderUseCase,
        private val resolveOnboardingFlowModeUseCase: ResolveOnboardingFlowModeUseCase,
        private val testApiProviderConnectionUseCase: TestApiProviderConnectionUseCase,
        private val applyApiModelMetadataDefaultsUseCase: ApplyApiModelMetadataDefaultsUseCase,
        private val fetchOpenRouterModelEndpointsUseCase: FetchOpenRouterModelEndpointsUseCase,
        private val fetchApiProviderModelDetailUseCase: FetchApiProviderModelDetailUseCase,
        private val loggingPort: LoggingPort,
    ) : ViewModel() {
        companion object {
            const val AGE_GATE_CONTENT_DESCRIPTION = "I confirm I am 18 or older"
            const val AUTOMATIC_ERROR_TRACKING_CONTENT_DESCRIPTION = "Allow automatic tracking of errors"
            private const val TAG = "OnboardingViewModel"
        }

        private val _uiState = MutableStateFlow(OnboardingUiState())
        val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

        private val _events = Channel<OnboardingEvent>(Channel.UNLIMITED)
        val events = _events.receiveAsFlow()

        private var ttsProviderDraftDomain: TtsProviderDraft? = null

        // Bumped on every discovery launch and whenever provider/key/baseUrl inputs
        // change mid-flight, so stale discovery completions are discarded.
        private var discoveryGeneration = 0

        init {
            viewModelScope.launch {
                refreshFlowMode()
            }
        }

        private suspend fun refreshFlowMode() {
            val flowMode = resolveOnboardingFlowModeUseCase().toUi()
            _uiState.update { state ->
                state.copy(
                    flowMode = flowMode,
                    selectedModelChoice =
                        when (flowMode) {
                            OnboardingFlowModeUi.RESTORED -> ModelChoice.RESTORED
                            OnboardingFlowModeUi.FULL ->
                                if (state.selectedModelChoice == ModelChoice.RESTORED) {
                                    ModelChoice.UNDECIDED
                                } else {
                                    state.selectedModelChoice
                                }
                        },
                )
            }
        }

        fun onAgeConfirmedChange(confirmed: Boolean) {
            _uiState.update { it.copy(ageConfirmed = confirmed) }
        }

        fun onAutomaticErrorTrackingChange(enabled: Boolean) {
            _uiState.update { it.copy(automaticErrorTrackingEnabled = enabled) }
        }

        fun onTosReviewedChange(reviewed: Boolean) {
            _uiState.update { it.copy(tosReviewed = reviewed) }
        }

        fun onTosAcceptedChange(accepted: Boolean) {
            _uiState.update { it.copy(tosAccepted = accepted) }
        }

        fun onNextStep() {
            val state = _uiState.value
            when (state.currentStep) {
                0 -> {
                    if (!state.ageConfirmed || !state.tosAccepted) return
                    if (state.flowMode == OnboardingFlowModeUi.RESTORED) {
                        onCompleteOnboarding()
                        return
                    }
                    _uiState.update { it.copy(currentStep = 1) }
                }
                1 -> {
                    when (state.selectedModelChoice) {
                        ModelChoice.LOCAL -> _uiState.update { it.copy(currentStep = 3) }
                        ModelChoice.API -> {
                            if (!state.hasSelectedProvider ||
                                state.apiKey.isBlank() ||
                                state.apiModelPresetDraft.modelId.isBlank()
                            ) {
                                return
                            }
                            _uiState.update { it.copy(currentStep = 2) }
                        }
                        ModelChoice.UNDECIDED,
                        ModelChoice.RESTORED,
                        -> return
                    }
                }
                2 -> _uiState.update { it.copy(currentStep = 3) }
                3 -> onCompleteOnboarding()
                else -> Unit
            }
        }

        fun onPreviousStep() {
            val state = _uiState.value
            val step = state.currentStep
            if (step > 0) {
                val previousStep =
                    if (step == 3 && state.selectedModelChoice == ModelChoice.LOCAL) {
                        1
                    } else {
                        step - 1
                    }
                _uiState.update { it.copy(currentStep = previousStep) }
            }
        }

        fun onModelChoiceSelected(choice: ModelChoice) {
            _uiState.update { it.copy(selectedModelChoice = choice) }
        }

        fun onProviderSelected(provider: ApiProviderUi) {
            val snapshot = _uiState.value
            if (snapshot.hasSelectedProvider && snapshot.apiModelAssetDraft.provider == provider) return
            discoveryGeneration++
            _uiState.update { state ->
                if (state.hasSelectedProvider && state.apiModelAssetDraft.provider == provider) {
                    state
                } else {
                    resetByokDraftsForProvider(
                        state,
                        state.apiModelAssetDraft.copy(
                            provider = provider,
                            baseUrl =
                                nextBaseUrlForProviderSwitch(
                                    state.apiModelAssetDraft.provider,
                                    state.apiModelAssetDraft.baseUrl,
                                    provider,
                                ),
                        ),
                    )
                }
            }
        }

        fun onApiModelAssetFieldChange(asset: ApiModelAssetUi) {
            val snapshot = _uiState.value
            if (asset.provider != snapshot.apiModelAssetDraft.provider ||
                asset.baseUrl != snapshot.apiModelAssetDraft.baseUrl
            ) {
                discoveryGeneration++
            }
            _uiState.update { state ->
                if (asset.provider != state.apiModelAssetDraft.provider) {
                    resetByokDraftsForProvider(state, asset)
                } else {
                    state.copy(
                        apiModelAssetDraft = asset,
                        apiModelDiscovery =
                            if (asset.baseUrl != state.apiModelAssetDraft.baseUrl) {
                                state.apiModelDiscovery.copy(isLoading = false)
                            } else {
                                state.apiModelDiscovery
                            },
                        connectionTestStatus = state.connectionTestStatus.resetIfSucceeded(),
                    )
                }
            }
        }

        fun onApiKeyChanged(key: String) {
            if (key != _uiState.value.apiKey) discoveryGeneration++
            _uiState.update { state ->
                state.copy(
                    apiKey = key,
                    apiModelDiscovery =
                        if (key != state.apiKey) {
                            state.apiModelDiscovery.copy(isLoading = false)
                        } else {
                            state.apiModelDiscovery
                        },
                    connectionTestStatus = state.connectionTestStatus.resetIfSucceeded(),
                )
            }
        }

        fun onBaseUrlChanged(url: String) {
            if (url != _uiState.value.apiModelAssetDraft.baseUrl) discoveryGeneration++
            _uiState.update { state ->
                state.copy(
                    apiModelAssetDraft = state.apiModelAssetDraft.copy(baseUrl = url),
                    apiModelDiscovery =
                        if (url != state.apiModelAssetDraft.baseUrl) {
                            state.apiModelDiscovery.copy(isLoading = false)
                        } else {
                            state.apiModelDiscovery
                        },
                    connectionTestStatus = state.connectionTestStatus.resetIfSucceeded(),
                )
            }
        }

        fun onApiModelConfigFieldChange(config: ApiModelConfigUi) {
            applyConfigChange(config)
        }

        fun onDiscoverModels() {
            val state = _uiState.value
            if (!state.hasSelectedProvider) return
            val providerUi = state.apiModelAssetDraft.provider
            val provider = providerUi.toDomain()
            val apiKeyAtLaunch = state.apiKey
            val baseUrlAtLaunch = state.apiModelAssetDraft.baseUrl
            val generation = ++discoveryGeneration
            _uiState.update { it.copy(apiModelDiscovery = it.apiModelDiscovery.copy(isLoading = true), discoveryError = null) }
            viewModelScope.launch {
                try {
                    val request =
                        ApiModelDiscoveryRequest(
                            provider = provider,
                            currentApiKey = state.apiKey,
                            credentialAlias = null,
                            baseUrl = state.apiModelAssetDraft.baseUrl,
                            selectedModelId = state.apiModelPresetDraft.modelId.takeIf { it.isNotBlank() },
                        )
                    val result = discoverApiModelsUseCase(request)
                    val models = result.models.filter { it.isChatCapable }.map { it.toUi() }
                    _uiState.update { current ->
                        if (isStaleDiscovery(current, generation, discoveryGeneration, providerUi, apiKeyAtLaunch, baseUrlAtLaunch)) {
                            current
                        } else {
                            val preset = current.apiModelPresetDraft.normalizeFromDiscoveredModels(models)
                            current.copy(
                                apiModelDiscovery =
                                    current.apiModelDiscovery.copy(
                                        models = models,
                                        filteredModels = filterDiscoveredModels(models, current.apiModelDiscovery),
                                        isLoading = false,
                                        isTruncated = result.isTruncated,
                                    ),
                                apiModelPresetDraft = preset,
                                discoveryError = null,
                            )
                        }
                    }
                } catch (e: Exception) {
                    if (!isStaleDiscovery(_uiState.value, generation, discoveryGeneration, providerUi, apiKeyAtLaunch, baseUrlAtLaunch)) {
                        loggingPort.error(TAG, "Model discovery failed", e)
                        _uiState.update { current ->
                            if (isStaleDiscovery(current, generation, discoveryGeneration, providerUi, apiKeyAtLaunch, baseUrlAtLaunch)) {
                                current
                            } else {
                                current.copy(
                                    apiModelDiscovery = current.apiModelDiscovery.copy(isLoading = false),
                                    discoveryError = e.message,
                                )
                            }
                        }
                    }
                }
            }
        }

        fun onUpdateModelSearchQuery(query: String) = updateDiscovery { it.copy(searchQuery = query) }

        fun onToggleModelProviderFilter(providerName: String) =
            updateDiscovery { discovery ->
                val filters =
                    if (providerName in discovery.providerFilters) {
                        discovery.providerFilters - providerName
                    } else {
                        discovery.providerFilters + providerName
                    }
                discovery.copy(providerFilters = filters)
            }

        fun onClearModelProviderFilters() = updateDiscovery { it.copy(providerFilters = emptySet()) }

        fun onUpdateModelSortOption(sortOption: ModelSortOption) = updateDiscovery { it.copy(sortOption = sortOption) }

        fun onTestApiProviderConnection() {
            val state = _uiState.value
            if (!state.hasSelectedProvider) return
            val providerUi = state.apiModelAssetDraft.provider
            val provider = providerUi.toDomain()
            if (state.apiKey.isBlank()) return
            val keyAtLaunch = state.apiKey
            val baseUrlAtLaunch = state.apiModelAssetDraft.baseUrl
            _uiState.update { it.copy(connectionTestStatus = ApiConnectionTestStatus.TESTING) }
            viewModelScope.launch {
                val result =
                    testApiProviderConnectionUseCase(
                        provider = provider,
                        currentApiKey = state.apiKey,
                        credentialAlias = null,
                        baseUrl = state.apiModelAssetDraft.baseUrl,
                    )
                _uiState.update { current ->
                    val stale =
                        current.apiKey != keyAtLaunch ||
                            current.apiModelAssetDraft.baseUrl != baseUrlAtLaunch ||
                            !current.hasSelectedProvider ||
                            current.apiModelAssetDraft.provider != providerUi
                    current.copy(
                        connectionTestStatus =
                            if (!stale && result.isSuccess) {
                                ApiConnectionTestStatus.SUCCESS
                            } else {
                                ApiConnectionTestStatus.IDLE
                            },
                    )
                }
            }
        }

        fun onShowOpenRouterProvidersSheet(show: Boolean) {
            if (!show) {
                _uiState.update { it.copy(isOpenRouterProvidersSheetOpen = false) }
                return
            }
            val state = _uiState.value
            val modelId = state.apiModelPresetDraft.modelId
            if (modelId.isBlank()) return
            _uiState.update {
                it.copy(
                    isOpenRouterProvidersSheetOpen = true,
                    openRouterEndpointsState = OpenRouterEndpointsUiState(isLoading = true),
                )
            }
            viewModelScope.launch {
                try {
                    val endpoints =
                        fetchOpenRouterModelEndpointsUseCase(
                            modelId = modelId,
                            currentApiKey = state.apiKey,
                            credentialAlias = state.apiModelAssetDraft.credentialAlias.takeIf { it.isNotBlank() },
                            baseUrl = state.apiModelAssetDraft.baseUrl,
                        )
                    _uiState.update {
                        it.copy(
                            openRouterEndpointsState =
                                OpenRouterEndpointsUiState(endpoints = endpoints.map { it.toUi() }),
                        )
                    }
                } catch (e: Exception) {
                    loggingPort.error(TAG, "OpenRouter endpoint fetch failed", e)
                    _uiState.update {
                        it.copy(
                            openRouterEndpointsState = OpenRouterEndpointsUiState(hasError = true),
                        )
                    }
                }
            }
        }

        fun onModelSelected(modelId: String) {
            applyConfigChange(_uiState.value.apiModelPresetDraft.copy(modelId = modelId))
        }

        fun onSkipMedia() {
            _uiState.update { it.copy(currentStep = 3) }
        }

        fun onSaveTtsProvider(draft: TtsProviderDraftUi) {
            ttsProviderDraftDomain = draft.toDomain()
            _uiState.update { it.copy(ttsProviderDraft = draft, isTtsConfigured = true) }
        }

        fun onMediaAssetFieldChange(asset: MediaProviderAssetUi) {
            val previous = _uiState.value.mediaProviderAssetDraft
            val scopeChanged =
                previous.provider != asset.provider ||
                    previous.baseUrl != asset.baseUrl ||
                    previous.credentialAlias != asset.credentialAlias ||
                    previous.capability != asset.capability
            val providerOrCapabilityChanged =
                previous.provider != asset.provider || previous.capability != asset.capability
            val storedAsset =
                if (providerOrCapabilityChanged) {
                    asset.copy(modelName = "", tasks = emptySet())
                } else {
                    asset
                }
            _uiState.update {
                it.copy(
                    mediaProviderAssetDraft = storedAsset,
                    isMediaConfigured = false,
                )
            }
            if (scopeChanged) {
                _uiState.update { it.copy(mediaDiscovery = ApiModelDiscoveryUiState()) }
                launchFetchMediaModels()
            } else if (
                previous.modelName != asset.modelName &&
                asset.provider == com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.FAL &&
                asset.modelName.isNotBlank()
            ) {
                enrichFalMediaTasks(asset)
            }
        }

        fun onMediaCapabilitySelected(capability: MediaCapabilityUi) {
            onMediaAssetFieldChange(_uiState.value.mediaProviderAssetDraft.copy(capability = capability))
        }

        fun onMediaApiKeyChanged(key: String) {
            _uiState.update { it.copy(mediaApiKey = key, isMediaConfigured = false) }
        }

        fun onMediaProviderConfirmed() {
            _uiState.update { it.copy(isMediaConfigured = true) }
        }

        fun onFetchMediaModels() {
            launchFetchMediaModels()
        }

        fun onUpdateMediaModelSearchQuery(query: String) {
            _uiState.update { state ->
                val discovery = state.mediaDiscovery.copy(searchQuery = query)
                state.copy(
                    mediaDiscovery =
                        discovery.copy(
                            filteredModels =
                                filterDiscoveredModels(
                                    discovery.models,
                                    discovery,
                                    requireChatCapability = false,
                                ),
                        ),
                )
            }
        }

        fun onToggleMediaModelProviderFilter(providerName: String) {
            _uiState.update { state ->
                val filters =
                    if (providerName in state.mediaDiscovery.providerFilters) {
                        state.mediaDiscovery.providerFilters - providerName
                    } else {
                        state.mediaDiscovery.providerFilters + providerName
                    }
                val discovery = state.mediaDiscovery.copy(providerFilters = filters)
                state.copy(
                    mediaDiscovery =
                        discovery.copy(
                            filteredModels =
                                filterDiscoveredModels(
                                    discovery.models,
                                    discovery,
                                    requireChatCapability = false,
                                ),
                        ),
                )
            }
        }

        fun onClearMediaModelProviderFilters() {
            _uiState.update { state ->
                val discovery = state.mediaDiscovery.copy(providerFilters = emptySet())
                state.copy(
                    mediaDiscovery =
                        discovery.copy(
                            filteredModels =
                                filterDiscoveredModels(
                                    discovery.models,
                                    discovery,
                                    requireChatCapability = false,
                                ),
                        ),
                )
            }
        }

        fun onUpdateMediaModelSortOption(sortOption: ModelSortOption) {
            _uiState.update { state ->
                val discovery = state.mediaDiscovery.copy(sortOption = sortOption)
                state.copy(
                    mediaDiscovery =
                        discovery.copy(
                            filteredModels =
                                filterDiscoveredModels(
                                    discovery.models,
                                    discovery,
                                    requireChatCapability = false,
                                ),
                        ),
                )
            }
        }

        private fun launchFetchMediaModels() {
            val state = _uiState.value
            val draft = state.mediaProviderAssetDraft
            val credentialAlias = draft.credentialAlias.takeIf { it.isNotBlank() }
            if (state.mediaApiKey.isBlank() && credentialAlias == null) return
            val providerAtLaunch = draft.provider
            val capabilityAtLaunch = draft.capability
            val baseUrlAtLaunch = draft.baseUrl
            _uiState.update {
                it.copy(
                    mediaDiscovery = it.mediaDiscovery.copy(isLoading = true),
                    mediaDiscoveryError = null,
                )
            }
            viewModelScope.launch {
                try {
                    val result =
                        discoverApiModelsUseCase(
                            ApiModelDiscoveryRequest(
                                provider = draft.provider.toDomain(),
                                currentApiKey = state.mediaApiKey,
                                credentialAlias = credentialAlias,
                                baseUrl = draft.baseUrl,
                                selectedModelId = draft.modelName.takeIf { it.isNotBlank() },
                            ),
                        )
                    val models =
                        filterMediaModelsForOnboarding(
                            result.models,
                            draft.capability.toDomain(),
                            draft.provider.toDomain(),
                        ).map { it.toUi() }
                    _uiState.update { current ->
                        val currentDraft = current.mediaProviderAssetDraft
                        if (currentDraft.provider != providerAtLaunch ||
                            currentDraft.capability != capabilityAtLaunch ||
                            currentDraft.baseUrl != baseUrlAtLaunch
                        ) {
                            return@update current
                        }
                        current.copy(
                            mediaDiscovery =
                                current.mediaDiscovery.copy(
                                    models = models,
                                    filteredModels =
                                        filterDiscoveredModels(
                                            models,
                                            current.mediaDiscovery,
                                            requireChatCapability = false,
                                        ),
                                    isLoading = false,
                                    isTruncated = result.isTruncated,
                                ),
                        )
                    }
                } catch (e: Exception) {
                    loggingPort.error(TAG, "Media model discovery failed", e)
                    _uiState.update { current ->
                        val currentDraft = current.mediaProviderAssetDraft
                        if (currentDraft.provider != providerAtLaunch ||
                            currentDraft.capability != capabilityAtLaunch ||
                            currentDraft.baseUrl != baseUrlAtLaunch
                        ) {
                            current
                        } else {
                            current.copy(
                                mediaDiscovery = current.mediaDiscovery.copy(isLoading = false),
                                mediaDiscoveryError = e.message,
                            )
                        }
                    }
                }
            }
        }

        private fun enrichFalMediaTasks(asset: MediaProviderAssetUi) {
            if (asset.provider.toDomain() != ApiProvider.FAL) return
            val catalogModel =
                _uiState.value.mediaDiscovery.models.find { it.modelId == asset.modelName }
            if (catalogModel != null && catalogModel.tasks.isNotEmpty()) return
            if (_uiState.value.mediaApiKey.isBlank() && asset.credentialAlias.isBlank()) return
            viewModelScope.launch {
                try {
                    val detail =
                        fetchApiProviderModelDetailUseCase(
                            provider = ApiProvider.FAL,
                            modelId = asset.modelName,
                            currentApiKey = _uiState.value.mediaApiKey,
                            credentialAlias = asset.credentialAlias.takeIf { it.isNotBlank() },
                            baseUrl = asset.baseUrl,
                        ) ?: return@launch
                    if (detail.tasks.isEmpty()) return@launch
                    _uiState.update { state ->
                        val current = state.mediaProviderAssetDraft
                        val updatedDiscovery =
                            if (state.mediaDiscovery.models.any { it.modelId == detail.id }) {
                                state.mediaDiscovery.copy(
                                    models =
                                        state.mediaDiscovery.models.map { model ->
                                            if (model.modelId == detail.id) detail.toUi() else model
                                        },
                                )
                            } else {
                                state.mediaDiscovery.copy(models = state.mediaDiscovery.models + detail.toUi())
                            }
                        state.copy(
                            mediaDiscovery =
                                updatedDiscovery.copy(
                                    filteredModels =
                                        filterDiscoveredModels(
                                            updatedDiscovery.models,
                                            updatedDiscovery,
                                            requireChatCapability = false,
                                        ),
                                ),
                            mediaProviderAssetDraft =
                                if (current.modelName == asset.modelName) {
                                    current.copy(tasks = detail.tasks.map { it.toAssignmentUi() }.toSet())
                                } else {
                                    current
                                },
                        )
                    }
                } catch (e: Exception) {
                    loggingPort.error(TAG, "fal.ai model detail fetch failed", e)
                }
            }
        }

        fun onCompleteOnboarding() {
            val state = _uiState.value
            if (!state.ageConfirmed) {
                _uiState.update { it.copy(saveError = "Age confirmation is required") }
                return
            }
            if (!state.tosAccepted) {
                _uiState.update { it.copy(saveError = "Terms of Service agreement is required") }
                return
            }

            viewModelScope.launch {
                if (state.flowMode == OnboardingFlowModeUi.FULL) {
                    refreshFlowMode()
                }
                val latestState = _uiState.value
                _uiState.update { it.copy(isSaving = true, saveError = null) }

                confirmAge()
                setAutomaticErrorTracking(latestState.automaticErrorTrackingEnabled)

                if (latestState.selectedModelChoice == ModelChoice.API) {
                    if (!latestState.hasSelectedProvider) {
                        _uiState.update { it.copy(isSaving = false, saveError = "No provider selected") }
                        return@launch
                    }
                    val provider = latestState.apiModelAssetDraft.provider.toDomain()
                    val credentials =
                        ApiCredentials(
                            id =
                                com.browntowndev.enclave.domain.model.config
                                    .ApiCredentialsId(""),
                            displayName = provider.name,
                            provider = provider,
                            baseUrl = latestState.apiModelAssetDraft.baseUrl?.takeIf { it.isNotBlank() },
                            credentialAlias = provider.name.lowercase(),
                        )
                    val result =
                        bulkAssignApiProviderUseCase(
                            credentials = credentials,
                            apiKey = latestState.apiKey,
                            presetDraft =
                                latestState.apiModelPresetDraft
                                    .copy(
                                        displayName =
                                            latestState.apiModelPresetDraft.displayName
                                                .ifBlank { latestState.apiModelPresetDraft.modelId },
                                    ).toApiPresetDraft(),
                        )
                    if (result.isFailure) {
                        _uiState.update {
                            it.copy(
                                isSaving = false,
                                saveError = result.exceptionOrNull()?.message,
                            )
                        }
                        return@launch
                    }
                }

                // Save deferred TTS provider if configured
                (ttsProviderDraftDomain ?: latestState.ttsProviderDraft?.toDomain())?.let { ttsDraft ->
                    val result = saveTtsProviderUseCase(ttsDraft)
                    if (result.isFailure) {
                        loggingPort.error(TAG, "Failed to save TTS provider during completion", result.exceptionOrNull())
                        _uiState.update {
                            it.copy(
                                isSaving = false,
                                saveError = result.exceptionOrNull()?.message ?: "Failed to save TTS provider",
                            )
                        }
                        return@launch
                    }
                }

                // Save deferred Media provider if configured
                if (latestState.isMediaConfigured) {
                    val draft = latestState.mediaProviderAssetDraft
                    try {
                        val asset =
                            com.browntowndev.enclave.domain.model.config.MediaProviderAsset(
                                id = com.browntowndev.enclave.domain.model.config.MediaProviderId(draft.id),
                                displayName = draft.displayName,
                                provider = draft.provider.toDomain(),
                                capability = draft.capability.toDomain(),
                                tasks = draft.tasks.map { it.toDomain() }.toSet(),
                                modelName = draft.modelName,
                                baseUrl = draft.baseUrl,
                                credentialAlias =
                                    draft.credentialAlias.takeIf { it.isNotBlank() }
                                        ?: draft.provider.toDomain().name.lowercase(),
                            )
                        saveMediaProviderUseCase(asset, latestState.mediaApiKey.takeIf { it.isNotBlank() })
                    } catch (e: Exception) {
                        loggingPort.error(TAG, "Failed to save media provider during completion", e)
                        _uiState.update {
                            it.copy(
                                isSaving = false,
                                saveError = e.message ?: "Failed to save media provider",
                            )
                        }
                        return@launch
                    }
                }

                val apiSlots = mutableSetOf<ModelType>()
                if (latestState.selectedModelChoice == ModelChoice.API) {
                    apiSlots.addAll(BulkAssignApiProviderUseCase.TEXT_SLOTS)
                    apiSlots.add(ModelType.VISION)
                }
                if (latestState.isMediaConfigured) {
                    apiSlots.add(ModelType.IMAGE_GENERATION)
                    apiSlots.add(ModelType.IMAGE_EDIT)
                }

                completeOnboarding()
                _uiState.update { it.copy(isSaving = false, saveError = null) }
                _events.send(OnboardingEvent.NavigateToChat(latestState.selectedModelChoice, apiSlots))
            }
        }

        /**
         * Shared reset for provider changes: fresh preset/discovery drafts, empty-model
         * parameter support (invoked here in the ViewModel), idle connection status,
         * and cleared key/error. [asset] already carries the switched provider/baseUrl.
         */
        private fun resetByokDraftsForProvider(
            state: OnboardingUiState,
            asset: ApiModelAssetUi,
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

        private fun updateDiscovery(transform: (ApiModelDiscoveryUiState) -> ApiModelDiscoveryUiState) {
            _uiState.update { state ->
                val discovery = transform(state.apiModelDiscovery)
                state.copy(
                    apiModelDiscovery =
                        discovery.copy(filteredModels = filterDiscoveredModels(discovery.models, discovery)),
                )
            }
        }

        private fun applyConfigChange(config: ApiModelConfigUi) {
            _uiState.update { state ->
                val modelChanged = config.modelId != state.apiModelPresetDraft.modelId
                val normalized =
                    if (modelChanged) {
                        config.copy(isFreshPreset = false).normalizeFromDiscoveredModels(state.apiModelDiscovery.models)
                    } else {
                        config.copy(isFreshPreset = false)
                    }
                val updated = if (modelChanged) applyMetadataDefaults(normalized, state) else normalized
                state.copy(
                    apiModelPresetDraft = updated,
                    apiModelParameterSupport =
                        applyApiModelMetadataDefaultsUseCase
                            .parameterSupport(provider = state.apiModelAssetDraft.provider.toDomain(), modelId = updated.modelId)
                            .toUi(),
                )
            }
        }

        private fun applyMetadataDefaults(
            preset: ApiModelConfigUi,
            state: OnboardingUiState,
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

    }

/**
 * A discovery completion is stale when a newer launch or a
 * provider/key/baseUrl change superseded it ([generation] !=
 * [currentGeneration]), or when the current inputs no longer match the
 * launch fingerprint. Top-level so the ViewModel stays under the
 * TooManyFunctions threshold after the ENC-723 discovery-guard helpers
 * merged onto the ENC-724 handlers.
 */
internal fun isStaleDiscovery(
    state: OnboardingUiState,
    generation: Int,
    currentGeneration: Int,
    providerUi: ApiProviderUi,
    apiKeyAtLaunch: String,
    baseUrlAtLaunch: String?,
): Boolean =
    generation != currentGeneration ||
        !state.hasSelectedProvider ||
        state.apiModelAssetDraft.provider != providerUi ||
        state.apiKey != apiKeyAtLaunch ||
        state.apiModelAssetDraft.baseUrl != baseUrlAtLaunch
