package com.browntowndev.enclave.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.application.usecase.onboarding.CompleteOnboardingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ConfirmAgeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SetAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.domain.model.download.LocalImagePackDownloadPolicy
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.onboarding.BulkAssignApiProviderUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveTtsProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.TtsProviderDraft
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CoroutineScope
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
import com.browntowndev.enclave.core.ui.component.byok.withClearedProviderFilters
import com.browntowndev.enclave.core.ui.component.byok.withProviderFilterToggled
import com.browntowndev.enclave.core.ui.component.byok.withSearchQuery
import com.browntowndev.enclave.core.ui.component.byok.withSortOption
import com.browntowndev.enclave.core.ui.component.byok.freshApiPresetDraft
import com.browntowndev.enclave.core.ui.component.byok.nextBaseUrlForProviderSwitch
import com.browntowndev.enclave.core.ui.component.assignment.normalizeFromDiscoveredModels
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.application.usecase.settings.TestApiProviderConnectionUseCase
import com.browntowndev.enclave.application.usecase.byok.FetchOpenRouterModelEndpointsUseCase
import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.defaultTtsModelId
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy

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
        saveMediaProviderUseCase: SaveMediaProviderUseCase,
        private val setDefaultModelUseCase: SetDefaultModelUseCase,
        private val resolveOnboardingFlowModeUseCase: ResolveOnboardingFlowModeUseCase,
        private val testApiProviderConnectionUseCase: TestApiProviderConnectionUseCase,
        private val applyApiModelMetadataDefaultsUseCase: ApplyApiModelMetadataDefaultsUseCase,
        private val fetchOpenRouterModelEndpointsUseCase: FetchOpenRouterModelEndpointsUseCase,
        fetchApiProviderModelDetailUseCase: FetchApiProviderModelDetailUseCase,
        private val loggingPort: LoggingPort,
        private val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        companion object {
            const val AGE_GATE_CONTENT_DESCRIPTION = "I confirm I am 18 or older"
            const val AUTOMATIC_ERROR_TRACKING_CONTENT_DESCRIPTION = "Allow automatic tracking of errors"
        }

        private val _uiState = MutableStateFlow(OnboardingUiState())
        val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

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
                loggingPort = loggingPort,
            )


        // Bumped on every discovery launch and whenever provider/key/baseUrl inputs
        // change mid-flight, so stale discovery completions are discarded.
        private var discoveryGeneration = 0

        init {
            viewModelScope.launch {
                refreshOnboardingFlowMode(_uiState, resolveOnboardingFlowModeUseCase)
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
                        applyApiModelMetadataDefaultsUseCase,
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
                    resetByokDraftsForProvider(state, asset, applyApiModelMetadataDefaultsUseCase)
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

        fun onApiModelConfigFieldChange(config: ApiModelConfigUi) {
            applyConfigChange(config, _uiState, applyApiModelMetadataDefaultsUseCase)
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
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!isStaleDiscovery(_uiState.value, generation, discoveryGeneration, providerUi, apiKeyAtLaunch, baseUrlAtLaunch)) {
                        errorHandler.handleError(
                            ViewModelErrorRequest(
                                operationName = "onboarding.model.discovery",
                                classification = FailureClassification.EXPECTED,
                                userMessage = "",
                                cause = e,
                                devMessage = e.message,
                            ),
                        )
                        _uiState.update { current ->
                            if (isStaleDiscovery(current, generation, discoveryGeneration, providerUi, apiKeyAtLaunch, baseUrlAtLaunch)) {
                                current
                            } else {
                                current.copy(
                                    apiModelDiscovery = current.apiModelDiscovery.copy(isLoading = false),
                                    discoveryError = "Model discovery failed",
                                )
                            }
                        }
                    }
                }
            }
        }

        fun onUpdateModelSearchQuery(query: String) {
            _uiState.update { it.copy(apiModelDiscovery = it.apiModelDiscovery.withSearchQuery(query)) }
        }

        fun onToggleModelProviderFilter(providerName: String) {
            _uiState.update {
                it.copy(apiModelDiscovery = it.apiModelDiscovery.withProviderFilterToggled(providerName))
            }
        }

        fun onClearModelProviderFilters() {
            _uiState.update { it.copy(apiModelDiscovery = it.apiModelDiscovery.withClearedProviderFilters()) }
        }

        fun onUpdateModelSortOption(sortOption: ModelSortOption) {
            _uiState.update { it.copy(apiModelDiscovery = it.apiModelDiscovery.withSortOption(sortOption)) }
        }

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
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorHandler.handleError(
                        ViewModelErrorRequest(
                            operationName = "onboarding.model.openrouterEndpoints",
                            classification = FailureClassification.EXPECTED,
                            userMessage = "",
                            cause = e,
                            devMessage = e.message,
                        ),
                    )
                    _uiState.update {
                        it.copy(
                            openRouterEndpointsState = OpenRouterEndpointsUiState(hasError = true),
                        )
                    }
                }
            }
        }

        fun onSkipMedia() {
            _uiState.update { it.copy(currentStep = 3) }
        }

        fun onTtsAssetFieldChange(asset: TtsProviderAssetUi) {
            val previous = _uiState.value.ttsProviderAssetDraft
            val scopeChanged =
                previous.provider != asset.provider ||
                    previous.baseUrl != asset.baseUrl ||
                    previous.credentialAlias != asset.credentialAlias
            val storedAsset =
                if (previous.provider != asset.provider) {
                    asset.copy(modelName = null, baseUrl = null)
                } else {
                    asset
                }
            _uiState.update {
                it.copy(
                    ttsProviderAssetDraft = storedAsset,
                    isTtsConfigured = false,
                )
            }
            if (scopeChanged) {
                _uiState.update { it.copy(ttsDiscovery = ApiModelDiscoveryUiState()) }
                launchFetchTtsModels(viewModelScope, _uiState, discoverApiModelsUseCase, errorHandler)
            }
        }

        fun onTtsApiKeyChanged(key: String) {
            _uiState.update { it.copy(ttsApiKey = key, isTtsConfigured = false) }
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
                    refreshOnboardingFlowMode(_uiState, resolveOnboardingFlowModeUseCase)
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
                        val failure = result.exceptionOrNull()
                        errorHandler.handleError(
                            ViewModelErrorRequest(
                                operationName = "onboarding.provider.assign",
                                classification = FailureClassification.EXPECTED,
                                userMessage = "Failed to save provider",
                                cause = failure,
                                devMessage = failure?.message,
                            ),
                        )
                        _uiState.update {
                            it.copy(
                                isSaving = false,
                                saveError = "Failed to save provider",
                            )
                        }
                        return@launch
                    }
                }

                // Save deferred TTS provider if configured
                if (latestState.isTtsConfigured) {
                    val draft = latestState.ttsProviderAssetDraft
                    val ttsDraft =
                        TtsProviderDraft(
                            id = com.browntowndev.enclave.domain.model.config.TtsProviderId(draft.id),
                            displayName = draft.displayName,
                            provider = draft.provider.toDomain(),
                            voiceName = draft.voiceName,
                            modelName =
                                draft.modelName?.takeIf { it.isNotBlank() }
                                    ?: if (
                                        draft.provider.toDomain() == ApiProvider.GOOGLE ||
                                        draft.provider.toDomain() == ApiProvider.FAL
                                    ) {
                                        defaultTtsModelId(draft.provider.toDomain())
                                    } else {
                                        null
                                    },
                            baseUrl = draft.baseUrl,
                            credentialAlias =
                                draft.credentialAlias.takeIf { it.isNotBlank() }
                                    ?: draft.provider.toDomain().name.lowercase(),
                            apiKey = latestState.ttsApiKey,
                            sourceCredentialAlias = null,
                        )
                    val result = saveTtsProviderUseCase(ttsDraft)
                    if (result.isFailure) {
                        val failure = result.exceptionOrNull()
                        errorHandler.handleError(
                            ViewModelErrorRequest(
                                operationName = "onboarding.tts.save",
                                classification = FailureClassification.EXPECTED,
                                userMessage = "Failed to save TTS provider",
                                cause = failure,
                                devMessage = failure?.message,
                            ),
                        )
                        _uiState.update {
                            it.copy(
                                isSaving = false,
                                saveError = "Failed to save TTS provider",
                            )
                        }
                        return@launch
                    }
                    // Honor the form's Use as Default toggle, mirroring Settings.
                    if (draft.useAsDefault) {
                        val outcome =
                            setDefaultModelUseCase(
                                modelType = ModelType.TTS,
                                localConfigId = null,
                                apiConfigId = null,
                                ttsProviderId = result.getOrThrow(),
                            )
                        val failure = outcome.failureOrNull()
                        if (failure != null) {
                            errorHandler.handleError(
                                ViewModelErrorRequest(
                                    operationName = "onboarding.tts.setDefault",
                                    classification = FailureClassification.EXPECTED,
                                    userMessage = "Failed to set default TTS provider",
                                    cause = failure,
                                    devMessage = failure.message,
                                ),
                            )
                            _uiState.update {
                                it.copy(
                                    isSaving = false,
                                    saveError = "Failed to set default TTS provider",
                                )
                            }
                            return@launch
                        }
                    }
                }

                // Save deferred Media provider if configured (assigns defaults
                // when the draft asks to be used as default).
                val mediaSlots: Set<ModelType>
                try {
                    mediaSlots = mediaCoordinator.saveConfiguredMediaProvider(latestState)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorHandler.handleError(
                        ViewModelErrorRequest(
                            operationName = "onboarding.media.save",
                            classification = FailureClassification.EXPECTED,
                            userMessage = "Failed to save media provider",
                            cause = e,
                            devMessage = e.message,
                        ),
                    )
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            saveError = "Failed to save media provider",
                        )
                    }
                    return@launch
                }

                val apiSlots = mutableSetOf<ModelType>()
                if (latestState.selectedModelChoice == ModelChoice.API) {
                    apiSlots.addAll(BulkAssignApiProviderUseCase.TEXT_SLOTS)
                    apiSlots.add(ModelType.VISION)
                }
                apiSlots.addAll(mediaSlots)
                // ENC-767: the API choice means no local models at all, and a
                // configured cloud media provider means image generation is
                // API-supplied either way; mark the local image slots as API
                // slots so local image packs are suppressed for these users.
                if (latestState.selectedModelChoice == ModelChoice.API || latestState.isMediaConfigured) {
                    apiSlots.addAll(LocalImagePackDownloadPolicy.LOCAL_IMAGE_SLOTS)
                }

                completeOnboarding()
                _uiState.update { it.copy(isSaving = false, saveError = null) }
                _events.send(OnboardingEvent.NavigateToChat(latestState.selectedModelChoice, apiSlots))
            }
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

/**
 * Private onboarding helpers kept top-level (like [isStaleDiscovery] below)
 * so the ViewModel stays under the detekt LargeClass / TooManyFunctions
 * thresholds without a class-level suppression.
 */
private suspend fun refreshOnboardingFlowMode(
    uiState: MutableStateFlow<OnboardingUiState>,
    resolveOnboardingFlowModeUseCase: ResolveOnboardingFlowModeUseCase,
) {
    val flowMode = resolveOnboardingFlowModeUseCase().toUi()
    uiState.update { state ->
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

/**
 * Shared reset for provider changes: fresh preset/discovery drafts, empty-model
 * parameter support (invoked here in the ViewModel), idle connection status,
 * and cleared key/error. [asset] already carries the switched provider/baseUrl.
 */
private fun resetByokDraftsForProvider(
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

private fun applyConfigChange(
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

private fun applyMetadataDefaults(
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

private fun launchFetchTtsModels(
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
                val currentDraft = current.ttsProviderAssetDraft
                if (currentDraft.provider != providerAtLaunch ||
                    currentDraft.baseUrl != baseUrlAtLaunch
                ) {
                    return@update current
                }
                current.copy(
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
                            isTruncated = result.isTruncated,
                        ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorHandler.handleError(
                ViewModelErrorRequest(
                    operationName = "onboarding.tts.discovery",
                    classification = FailureClassification.EXPECTED,
                    userMessage = "",
                    cause = e,
                    devMessage = e.message,
                ),
            )
            uiState.update { current ->
                val currentDraft = current.ttsProviderAssetDraft
                if (currentDraft.provider != providerAtLaunch ||
                    currentDraft.baseUrl != baseUrlAtLaunch
                ) {
                    current
                } else {
                    current.copy(
                        ttsDiscovery = current.ttsDiscovery.copy(isLoading = false),
                        ttsDiscoveryError = "TTS model discovery failed",
                    )
                }
            }
        }
    }
}
