package com.browntowndev.enclave.feature.onboarding.steps

/**
 * The one filled forward action for an onboarding step footer (ENC-1456):
 * label, click, and enabled state travel together so a step can never
 * pass a label without its action (or the reverse).
 */
internal data class OnboardingForwardAction(
    val text: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
)
