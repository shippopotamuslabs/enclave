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
import com.browntowndev.enclave.core.ui.component.byok.nextBaseUrlForProviderSwitch
import com.browntowndev.enclave.core.ui.component.assignment.normalizeFromDiscoveredModels
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.application.usecase.settings.TestApiProviderConnectionUseCase
import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy

/**
 * Terms/model-choice/discovery events split out of [OnboardingViewModel] so the class stays under the TooManyFunctions threshold (ENC-943).
 */

fun OnboardingViewModel.onAgeConfirmedChange(confirmed: Boolean) {
    mutableUiStateFlow().update { it.copy(ageConfirmed = confirmed) }
}

fun OnboardingViewModel.onAutomaticErrorTrackingChange(enabled: Boolean) {
    mutableUiStateFlow().update { it.copy(automaticErrorTrackingEnabled = enabled) }
}

fun OnboardingViewModel.onTosReviewedChange(reviewed: Boolean) {
    mutableUiStateFlow().update { it.copy(tosReviewed = reviewed) }
}

fun OnboardingViewModel.onTosAcceptedChange(accepted: Boolean) {
    mutableUiStateFlow().update { it.copy(tosAccepted = accepted) }
}

fun OnboardingViewModel.onModelChoiceSelected(choice: ModelChoice) {
    mutableUiStateFlow().update { it.copy(selectedModelChoice = choice) }
}

fun OnboardingViewModel.onProviderSelected(provider: ApiProviderUi) {
    val snapshot = mutableUiStateFlow().value
    if (snapshot.hasSelectedProvider && snapshot.apiModelAssetDraft.provider == provider) return
    discoveryGeneration++
    mutableUiStateFlow().update { state ->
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

fun OnboardingViewModel.onApiModelAssetFieldChange(asset: ApiModelAssetUi) {
    val snapshot = mutableUiStateFlow().value
    if (asset.provider != snapshot.apiModelAssetDraft.provider ||
        asset.baseUrl != snapshot.apiModelAssetDraft.baseUrl
    ) {
        discoveryGeneration++
    }
    mutableUiStateFlow().update { state ->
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

fun OnboardingViewModel.onApiKeyChanged(key: String) {
    if (key != mutableUiStateFlow().value.apiKey) discoveryGeneration++
    mutableUiStateFlow().update { state ->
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

fun OnboardingViewModel.onApiModelConfigFieldChange(config: ApiModelConfigUi) {
    applyConfigChange(config, mutableUiStateFlow(), applyApiModelMetadataDefaultsUseCase)
}

fun OnboardingViewModel.onDiscoverModels() {
    val state = mutableUiStateFlow().value
    if (!state.hasSelectedProvider) return
    val providerUi = state.apiModelAssetDraft.provider
    val provider = providerUi.toDomain()
    val apiKeyAtLaunch = state.apiKey
    val baseUrlAtLaunch = state.apiModelAssetDraft.baseUrl
    val generation = ++discoveryGeneration
    val launch =
        ApiDiscoveryLaunch(
            generation = generation,
            providerUi = providerUi,
            apiKeyAtLaunch = apiKeyAtLaunch,
            baseUrlAtLaunch = baseUrlAtLaunch,
        )
    mutableUiStateFlow().update { it.copy(apiModelDiscovery = it.apiModelDiscovery.copy(isLoading = true), discoveryError = null) }
    vmScope.launch {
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
            mutableUiStateFlow().update { current ->
                apiDiscoverySuccessState(current, launch, discoveryGeneration, models, result.isTruncated)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isStaleDiscovery(
                isStaleDiscoveryArgs = IsStaleDiscoveryArgs(
                    state = mutableUiStateFlow().value,
                    generation = generation,
                    currentGeneration = discoveryGeneration,
                    providerUi = providerUi,
                    apiKeyAtLaunch = apiKeyAtLaunch,
                    baseUrlAtLaunch = baseUrlAtLaunch,
                ),
            )) {
                errorHandler.handleOnboardingFailure(
                    operationName = "onboarding.model.discovery",
                    userMessage = "",
                    cause = e,
                    devMessage = "onboarding_model_discovery_failed",
                )
                mutableUiStateFlow().update { current ->
                    apiDiscoveryFailureState(current, launch, discoveryGeneration)
                }
            }
        }
    }
}
