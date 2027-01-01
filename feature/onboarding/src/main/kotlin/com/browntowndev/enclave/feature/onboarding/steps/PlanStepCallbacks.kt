package com.browntowndev.enclave.feature.onboarding.steps

import com.browntowndev.enclave.feature.onboarding.OnboardingPlanUi

/** Plan reading and checkout state for the plan onboarding step (ENC-1453 grouping). */
data class PlanStepUiState(
    val planState: OnboardingPlanUi,
    val isRefreshingPlan: Boolean,
    val isStartingCheckout: Boolean,
    val checkoutErrorMessage: String?,
)

/** Subscribe/refresh/navigation callbacks for the plan onboarding step (ENC-1438 grouping). */
data class PlanStepCallbacks(
    val onSubscribeClick: () -> Unit,
    val onRefreshClick: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
)
