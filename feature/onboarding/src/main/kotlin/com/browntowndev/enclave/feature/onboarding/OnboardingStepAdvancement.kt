package com.browntowndev.enclave.feature.onboarding

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal fun advanceOnboardingFromTermsStep(
    state: OnboardingUiState,
    uiState: MutableStateFlow<OnboardingUiState>,
    onCompleteOnboarding: () -> Unit,
) {
    if (!state.ageConfirmed || !state.tosAccepted) return
    if (state.flowMode == OnboardingFlowModeUi.RESTORED) {
        onCompleteOnboarding()
        return
    }
    uiState.update { it.copy(currentStep = 1) }
}

internal fun advanceOnboardingFromModelChoiceStep(
    state: OnboardingUiState,
    uiState: MutableStateFlow<OnboardingUiState>,
) {
    when (state.selectedModelChoice) {
        ModelChoice.LOCAL -> uiState.update { it.copy(currentStep = 3) }
        ModelChoice.SET_UP_LATER -> uiState.update { it.copy(currentStep = 2) }
        ModelChoice.API -> {
            if (!state.hasSelectedProvider || state.apiKey.isBlank() || state.apiModelPresetDraft.modelId.isBlank()) {
                return
            }
            uiState.update { it.copy(currentStep = 2) }
        }
        ModelChoice.UNDECIDED, ModelChoice.RESTORED -> return
    }
}
