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
 * Discovery-filter/connection/TTS events split out of [OnboardingViewModel] so the class stays under the TooManyFunctions threshold (ENC-943).
 */

fun OnboardingViewModel.onUpdateModelSearchQuery(query: String) {
    mutableUiStateFlow().update { it.copy(apiModelDiscovery = it.apiModelDiscovery.withSearchQuery(query)) }
}

fun OnboardingViewModel.onToggleModelProviderFilter(providerName: String) {
    mutableUiStateFlow().update {
        it.copy(apiModelDiscovery = it.apiModelDiscovery.withProviderFilterToggled(providerName))
    }
}

fun OnboardingViewModel.onClearModelProviderFilters() {
    mutableUiStateFlow().update { it.copy(apiModelDiscovery = it.apiModelDiscovery.withClearedProviderFilters()) }
}

fun OnboardingViewModel.onUpdateModelSortOption(sortOption: ModelSortOption) {
    mutableUiStateFlow().update { it.copy(apiModelDiscovery = it.apiModelDiscovery.withSortOption(sortOption)) }
}

fun OnboardingViewModel.onTestApiProviderConnection() {
    val state = mutableUiStateFlow().value
    if (!state.hasSelectedProvider) return
    val providerUi = state.apiModelAssetDraft.provider
    val provider = providerUi.toDomain()
    if (state.apiKey.isBlank()) return
    val keyAtLaunch = state.apiKey
    val baseUrlAtLaunch = state.apiModelAssetDraft.baseUrl
    mutableUiStateFlow().update { it.copy(connectionTestStatus = ApiConnectionTestStatus.TESTING) }
    vmScope.launch {
        val result =
            testApiProviderConnectionUseCase(
                provider = provider,
                currentApiKey = state.apiKey,
                credentialAlias = null,
                baseUrl = state.apiModelAssetDraft.baseUrl,
            )
        mutableUiStateFlow().update { current ->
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

fun OnboardingViewModel.onShowOpenRouterProvidersSheet(show: Boolean) {
    if (!show) {
        mutableUiStateFlow().update { it.copy(isOpenRouterProvidersSheetOpen = false) }
        return
    }
    val state = mutableUiStateFlow().value
    val modelId = state.apiModelPresetDraft.modelId
    if (modelId.isBlank()) return
    // ENC-1168 (F7): the OpenRouter endpoints leg was deleted with
    // the direct catalog fetches; the sheet shows the empty state.
    mutableUiStateFlow().update {
        it.copy(
            isOpenRouterProvidersSheetOpen = true,
            openRouterEndpointsState = OpenRouterEndpointsUiState(endpoints = emptyList()),
        )
    }
}

fun OnboardingViewModel.onTtsAssetFieldChange(asset: TtsProviderAssetUi) {
    val previous = mutableUiStateFlow().value.ttsProviderAssetDraft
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
    mutableUiStateFlow().update {
        it.copy(
            ttsProviderAssetDraft = storedAsset,
            isTtsConfigured = false,
        )
    }
    if (scopeChanged) {
        mutableUiStateFlow().update { it.copy(ttsDiscovery = ApiModelDiscoveryUiState()) }
        launchFetchTtsModels(vmScope, mutableUiStateFlow(), discoverApiModelsUseCase, errorHandler)
    }
}

fun OnboardingViewModel.onTtsApiKeyChanged(key: String) {
    mutableUiStateFlow().update { it.copy(ttsApiKey = key, isTtsConfigured = false) }
}

fun OnboardingViewModel.onNextStep() {
    val state = mutableUiStateFlow().value
    when (state.currentStep) {
        0 -> {
            if (state.ageConfirmed && state.tosAccepted && state.flowMode == OnboardingFlowModeUi.RESTORED) {
                onCompleteOnboarding()
            } else {
                mutableUiStateFlow().update { current -> advanceOnboardingFromTermsStep(current) }
            }
        }
        OnboardingViewModel.SIGN_IN_STEP ->
            mutableUiStateFlow().update { current -> advanceOnboardingFromSignInStep(current) }
        OnboardingViewModel.PLAN_STEP ->
            mutableUiStateFlow().update { current -> advanceOnboardingFromPlanStep(current) }
        OnboardingViewModel.MEDIA_STEP ->
            mutableUiStateFlow().update { it.copy(currentStep = OnboardingViewModel.COMPLETION_STEP) }
        OnboardingViewModel.COMPLETION_STEP -> onCompleteOnboarding()
        else -> Unit
    }
}
