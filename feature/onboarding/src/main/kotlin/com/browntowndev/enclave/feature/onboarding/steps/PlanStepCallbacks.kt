package com.browntowndev.enclave.feature.onboarding.steps

/** Subscribe/refresh/navigation callbacks for the plan onboarding step (ENC-1438 grouping). */
data class PlanStepCallbacks(
    val onSubscribeClick: () -> Unit,
    val onRefreshClick: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
)
