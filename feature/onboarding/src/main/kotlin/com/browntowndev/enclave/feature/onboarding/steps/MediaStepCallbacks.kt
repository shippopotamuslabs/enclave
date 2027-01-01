package com.browntowndev.enclave.feature.onboarding.steps

/**
 * Navigation callbacks for the media onboarding step (ENC-1438 grouping).
 * ENC-1376: no skip callback — Continue (onNext) is the only forward
 * action; the entitled-only flow has nothing to skip (ENC-1451).
 */
data class MediaStepCallbacks(
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
)
