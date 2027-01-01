package com.browntowndev.enclave.feature.onboarding

/**
 * FULL flow step order (ENC-588, ENC-1451): welcome/legal gate (0),
 * sign-in (1), Enclave Cloud plan (2), optional media (3), completion (4).
 * The welcome step also waits for the first flow-mode resolution
 * (ENC-1452): leaving it under the default FULL mode while resolution
 * is still pending would freeze FULL in and forfeit RESTORED.
 * Sign-in is required: the sign-in step advances only once signed in.
 * The plan step advances only when entitled, and completion is reachable
 * only from the media step while entitled. A subscription is required to
 * enter the app (ENC-1450), so no step offers a path around sign-in or
 * the plan gate.
 */
private fun advanceWhen(
    state: OnboardingUiState,
    targetStep: Int,
    predicate: (OnboardingUiState) -> Boolean,
): OnboardingUiState =
    if (state.flowMode == OnboardingFlowModeUi.RESTORED || !predicate(state)) {
        state
    } else {
        state.copy(currentStep = targetStep)
    }

internal fun advanceOnboardingFromTermsStep(state: OnboardingUiState): OnboardingUiState =
    advanceWhen(state, OnboardingViewModel.SIGN_IN_STEP) {
        it.ageConfirmed && it.tosAccepted && it.isFlowModeResolved
    }

internal fun advanceOnboardingFromSignInStep(state: OnboardingUiState): OnboardingUiState =
    advanceWhen(state, OnboardingViewModel.PLAN_STEP) {
        it.signInState == OnboardingSignInUi.SIGNED_IN
    }

internal fun advanceOnboardingFromPlanStep(state: OnboardingUiState): OnboardingUiState =
    advanceWhen(state, OnboardingViewModel.MEDIA_STEP) {
        it.planState == OnboardingPlanUi.ENTITLED
    }

internal fun advanceOnboardingFromMediaStep(state: OnboardingUiState): OnboardingUiState =
    advanceWhen(state, OnboardingViewModel.COMPLETION_STEP) {
        it.planState == OnboardingPlanUi.ENTITLED
    }

/**
 * Reverse routing for a fresh entitlement reading (ENC-1451): the reactive
 * listener is async, so a revocation can land after the user advanced past
 * the plan step. A signed-out reading past sign-in routes back to sign-in.
 * A not-entitled, unknown (checking), or error reading on the media or
 * completion step routes back to the plan step, where Subscribe/Refresh
 * live. RESTORED keeps its single welcome step.
 */
internal fun OnboardingUiState.reconcileStepForEntitlement(plan: OnboardingPlanUi): Int =
    when {
        flowMode != OnboardingFlowModeUi.FULL -> currentStep
        plan == OnboardingPlanUi.SIGNED_OUT && currentStep > OnboardingViewModel.SIGN_IN_STEP ->
            OnboardingViewModel.SIGN_IN_STEP
        (plan == OnboardingPlanUi.NOT_ENTITLED || plan == OnboardingPlanUi.UNKNOWN || plan == OnboardingPlanUi.ERROR) &&
            (currentStep == OnboardingViewModel.MEDIA_STEP ||
                currentStep == OnboardingViewModel.COMPLETION_STEP) ->
            OnboardingViewModel.PLAN_STEP
        else -> currentStep
    }
