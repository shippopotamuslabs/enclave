package com.browntowndev.enclave.feature.onboarding.steps

/** Navigation callbacks for the media onboarding step (ENC-1438 grouping). */
data class MediaStepCallbacks(
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onSkip: () -> Unit = {},
)
