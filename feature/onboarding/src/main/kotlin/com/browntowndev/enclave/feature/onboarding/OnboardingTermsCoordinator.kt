package com.browntowndev.enclave.feature.onboarding

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Terms (welcome/legal) gate state and step advancement for
 * [OnboardingViewModel]: age/automatic-error-tracking/TOS toggles and the
 * next-step decision for every step. Completion stays with
 * [OnboardingCompletionCoordinator]; this coordinator asks for it through
 * [onCompleteOnboarding] when the final step confirms.
 */
internal class OnboardingTermsCoordinator(
    private val uiState: MutableStateFlow<OnboardingUiState>,
    private val onCompleteOnboarding: () -> Unit,
) {
    fun onAgeConfirmedChange(confirmed: Boolean) {
        uiState.update { it.copy(ageConfirmed = confirmed) }
    }

    fun onAutomaticErrorTrackingChange(enabled: Boolean) {
        uiState.update { it.copy(automaticErrorTrackingEnabled = enabled) }
    }

    fun onTosReviewedChange(reviewed: Boolean) {
        uiState.update { it.copy(tosReviewed = reviewed) }
    }

    fun onTosAcceptedChange(accepted: Boolean) {
        uiState.update { it.copy(tosAccepted = accepted) }
    }

    fun onNextStep() {
        val state = uiState.value
        when (state.currentStep) {
            0 -> {
                if (state.ageConfirmed && state.tosAccepted && state.flowMode == OnboardingFlowModeUi.RESTORED) {
                    onCompleteOnboarding()
                } else {
                    uiState.update { current -> advanceOnboardingFromTermsStep(current) }
                }
            }
            OnboardingViewModel.SIGN_IN_STEP ->
                uiState.update { current -> advanceOnboardingFromSignInStep(current) }
            OnboardingViewModel.PLAN_STEP ->
                uiState.update { current -> advanceOnboardingFromPlanStep(current) }
            OnboardingViewModel.MEDIA_STEP ->
                uiState.update { it.copy(currentStep = OnboardingViewModel.COMPLETION_STEP) }
            OnboardingViewModel.COMPLETION_STEP -> onCompleteOnboarding()
            else -> Unit
        }
    }
}

fun OnboardingViewModel.onAgeConfirmedChange(confirmed: Boolean) {
    termsCoordinator.onAgeConfirmedChange(confirmed)
}

fun OnboardingViewModel.onAutomaticErrorTrackingChange(enabled: Boolean) {
    termsCoordinator.onAutomaticErrorTrackingChange(enabled)
}

fun OnboardingViewModel.onTosReviewedChange(reviewed: Boolean) {
    termsCoordinator.onTosReviewedChange(reviewed)
}

fun OnboardingViewModel.onTosAcceptedChange(accepted: Boolean) {
    termsCoordinator.onTosAcceptedChange(accepted)
}

fun OnboardingViewModel.onNextStep() {
    termsCoordinator.onNextStep()
}
