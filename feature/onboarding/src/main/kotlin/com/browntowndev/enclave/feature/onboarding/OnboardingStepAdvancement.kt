package com.browntowndev.enclave.feature.onboarding

internal fun advanceOnboardingFromTermsStep(state: OnboardingUiState): OnboardingUiState {
    if (!state.ageConfirmed || !state.tosAccepted) return state
    if (state.flowMode == OnboardingFlowModeUi.RESTORED) return state
    return state.copy(currentStep = 1)
}

internal fun advanceOnboardingFromModelChoiceStep(state: OnboardingUiState): OnboardingUiState {
    return when (state.selectedModelChoice) {
        ModelChoice.LOCAL -> state.copy(currentStep = 3)
        ModelChoice.SET_UP_LATER -> state.copy(currentStep = 2)
        ModelChoice.API -> {
            if (!state.hasSelectedProvider || state.apiKey.isBlank() || state.apiModelPresetDraft.modelId.isBlank()) {
                state
            } else {
                state.copy(currentStep = 2)
            }
        }
        ModelChoice.UNDECIDED, ModelChoice.RESTORED -> state
    }
}
