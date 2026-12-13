package com.browntowndev.enclave.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.usecase.onboarding.CompleteOnboardingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ConfirmAgeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SetAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.domain.model.download.LocalImagePackDownloadPolicy
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.onboarding.BulkAssignApiProviderUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft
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

        private var selectedProviderDomain: ApiProvider? = null
        private var ttsProviderDraftDomain: TtsProviderDraft? = null
        private var mediaProviderDraftDomain: MediaProviderDraft? = null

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
                            if (state.selectedProvider == null || state.apiKey.isBlank() || state.selectedModelId.isBlank()) return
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
            selectedProviderDomain = provider.toDomain()
            _uiState.update { state ->
                if (state.selectedProvider != provider) {
                    state.copy(
                        selectedProvider = provider,
                        apiKey = "",
                        baseUrl = "",
                        discoveredModels = emptyList(),
                        selectedModelId = "",
                        discoveryError = null,
                    )
                } else {
                    state
                }
            }
        }

        fun onApiKeyChanged(key: String) {
            _uiState.update { it.copy(apiKey = key) }
        }

        fun onBaseUrlChanged(url: String) {
            _uiState.update { it.copy(baseUrl = url) }
        }

        fun onDiscoverModels() {
            val state = _uiState.value
            val provider = selectedProviderDomain ?: state.selectedProvider?.toDomain() ?: return
            _uiState.update { it.copy(isDiscoveringModels = true, discoveryError = null) }
            viewModelScope.launch {
                try {
                    val request =
                        ApiModelDiscoveryRequest(
                            provider = provider,
                            currentApiKey = state.apiKey,
                            credentialAlias = null,
                            baseUrl = state.baseUrl.takeIf { it.isNotBlank() },
                            selectedModelId = null,
                        )
                    val result = discoverApiModelsUseCase(request)
                    _uiState.update {
                        it.copy(
                            isDiscoveringModels = false,
                            discoveredModels = result.models.map { it.toUi() },
                            discoveryError = null,
                        )
                    }
                } catch (e: Exception) {
                    loggingPort.error(TAG, "Model discovery failed", e)
                    _uiState.update {
                        it.copy(
                            isDiscoveringModels = false,
                            discoveryError = e.message,
                        )
                    }
                }
            }
        }

        fun onModelSelected(modelId: String) {
            _uiState.update { it.copy(selectedModelId = modelId) }
        }

        fun onSkipMedia() {
            _uiState.update { it.copy(currentStep = 3) }
        }

        fun onSaveTtsProvider(draft: TtsProviderDraftUi) {
            ttsProviderDraftDomain = draft.toDomain()
            _uiState.update { it.copy(ttsProviderDraft = draft, isTtsConfigured = true) }
        }

        fun onSaveMediaProvider(draft: MediaProviderDraftUi) {
            mediaProviderDraftDomain = draft.toDomain()
            _uiState.update { it.copy(mediaProviderDraft = draft, isMediaConfigured = true) }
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
                    val provider =
                        selectedProviderDomain ?: latestState.selectedProvider?.toDomain() ?: run {
                            _uiState.update { it.copy(isSaving = false, saveError = "No provider selected") }
                            return@launch
                        }
                    val credentials =
                        ApiCredentials(
                            id =
                                com.browntowndev.enclave.domain.model.config
                                    .ApiCredentialsId(""),
                            displayName = provider.name,
                            provider = provider,
                            baseUrl = latestState.baseUrl.takeIf { it.isNotBlank() },
                            credentialAlias = provider.name.lowercase(),
                        )
                    val result =
                        bulkAssignApiProviderUseCase(
                            credentials = credentials,
                            apiKey = latestState.apiKey,
                            presetDraft =
                                ApiPresetDraft(
                                    modelId = latestState.selectedModelId,
                                    displayName = latestState.selectedModelId,
                                ),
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
                (mediaProviderDraftDomain ?: latestState.mediaProviderDraft?.toDomain())?.let { mediaDraft ->
                    try {
                        val asset =
                            com.browntowndev.enclave.domain.model.config.MediaProviderAsset(
                                id = mediaDraft.id,
                                displayName = mediaDraft.displayName,
                                provider = mediaDraft.provider,
                                modelName = mediaDraft.modelId,
                                capability = mediaDraft.capability,
                                baseUrl = mediaDraft.baseUrl,
                                credentialAlias = mediaDraft.credentialAlias,
                            )
                        saveMediaProviderUseCase(asset, mediaDraft.apiKey.takeIf { it.isNotBlank() })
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
                // The API choice means no local models at all: image slots are API slots
                // whether the user configured a cloud media provider or skipped media
                // setup. Without this, local image packs download for API users who
                // skipped the media step. A configured media draft implies the same.
                if (latestState.selectedModelChoice == ModelChoice.API ||
                    mediaProviderDraftDomain != null ||
                    latestState.mediaProviderDraft != null
                ) {
                    apiSlots.addAll(LocalImagePackDownloadPolicy.LOCAL_IMAGE_SLOTS)
                }

                completeOnboarding()
                _uiState.update { it.copy(isSaving = false, saveError = null) }
                _events.send(OnboardingEvent.NavigateToChat(latestState.selectedModelChoice, apiSlots))
            }
        }
    }
