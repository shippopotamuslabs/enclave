package com.browntowndev.enclave.feature.onboarding

/**
 * FULL flow step order (ENC-588): welcome/legal gate (0), sign-in (1),
 * Enclave Cloud plan (2), optional media (3), completion (4). Sign-in and
 * plan steps always advance: skipping sign-in keeps local mode working, and
 * continuing without a plan keeps local/BYOK setup available in Settings.
 */
internal fun advanceOnboardingFromTermsStep(state: OnboardingUiState): OnboardingUiState {
    if (!state.ageConfirmed || !state.tosAccepted) return state
    if (state.flowMode == OnboardingFlowModeUi.RESTORED) return state
    return state.copy(currentStep = OnboardingViewModel.SIGN_IN_STEP)
}

internal fun advanceOnboardingFromSignInStep(state: OnboardingUiState): OnboardingUiState =
    if (state.flowMode == OnboardingFlowModeUi.RESTORED) {
        state
    } else {
        state.copy(currentStep = OnboardingViewModel.PLAN_STEP)
    }

internal fun advanceOnboardingFromPlanStep(state: OnboardingUiState): OnboardingUiState =
    if (state.flowMode == OnboardingFlowModeUi.RESTORED) {
        state
    } else {
        state.copy(currentStep = OnboardingViewModel.MEDIA_STEP)
    }

/**
 * Legacy model-choice advancement, kept for the preserved BYOK configure
 * surface. The default onboarding path no longer routes through it
 * (ENC-588); RESTORED detection stays in the completion coordinator.
 */
internal fun advanceOnboardingFromModelChoiceStep(state: OnboardingUiState): OnboardingUiState {
    return when (state.selectedModelChoice) {
        ModelChoice.LOCAL -> state.copy(currentStep = OnboardingViewModel.COMPLETION_STEP)
        ModelChoice.SET_UP_LATER -> state.copy(currentStep = OnboardingViewModel.MEDIA_STEP)
        ModelChoice.API -> {
            if (!state.hasSelectedProvider || state.apiKey.isBlank() || state.apiModelPresetDraft.modelId.isBlank()) {
                state
            } else {
                state.copy(currentStep = OnboardingViewModel.MEDIA_STEP)
            }
        }
        ModelChoice.UNDECIDED, ModelChoice.RESTORED -> state
    }
}
