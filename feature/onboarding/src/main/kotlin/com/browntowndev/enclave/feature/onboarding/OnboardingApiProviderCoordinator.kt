package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.nextBaseUrlForProviderSwitch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * API provider selection and draft editing for [OnboardingViewModel]:
 * model choice, provider/asset/key/config changes. Provider, key, and
 * baseUrl edits bump the shared [OnboardingDiscoveryGeneration] so an
 * in-flight discovery in [OnboardingModelDiscoveryCoordinator] is
 * discarded as stale.
 */
internal class OnboardingApiProviderCoordinator(
    private val uiState: MutableStateFlow<OnboardingUiState>,
    private val discoveryGeneration: OnboardingDiscoveryGeneration,
    private val applyApiModelMetadataDefaultsUseCase: ApplyApiModelMetadataDefaultsUseCase,
) {
    fun onModelChoiceSelected(choice: ModelChoice) {
        uiState.update { it.copy(selectedModelChoice = choice) }
    }

    fun onProviderSelected(provider: ApiProviderUi) {
        val snapshot = uiState.value
        if (snapshot.hasSelectedProvider && snapshot.apiModelAssetDraft.provider == provider) return
        discoveryGeneration.value++
        uiState.update { state ->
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
        val snapshot = uiState.value
        if (asset.provider != snapshot.apiModelAssetDraft.provider ||
            asset.baseUrl != snapshot.apiModelAssetDraft.baseUrl
        ) {
            discoveryGeneration.value++
        }
        uiState.update { state ->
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
        if (key != uiState.value.apiKey) discoveryGeneration.value++
        uiState.update { state ->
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
        applyConfigChange(config, uiState, applyApiModelMetadataDefaultsUseCase)
    }
}

fun OnboardingViewModel.onModelChoiceSelected(choice: ModelChoice) {
    apiProviderCoordinator.onModelChoiceSelected(choice)
}

fun OnboardingViewModel.onProviderSelected(provider: ApiProviderUi) {
    apiProviderCoordinator.onProviderSelected(provider)
}

fun OnboardingViewModel.onApiModelAssetFieldChange(asset: ApiModelAssetUi) {
    apiProviderCoordinator.onApiModelAssetFieldChange(asset)
}

fun OnboardingViewModel.onApiKeyChanged(key: String) {
    apiProviderCoordinator.onApiKeyChanged(key)
}

fun OnboardingViewModel.onApiModelConfigFieldChange(config: ApiModelConfigUi) {
    apiProviderCoordinator.onApiModelConfigFieldChange(config)
}
