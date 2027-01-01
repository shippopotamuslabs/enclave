package com.browntowndev.enclave.feature.onboarding.steps

/** Sign-in/continue/back callbacks for the sign-in onboarding step (ENC-1438 grouping). */
data class SignInStepCallbacks(
    val onSignInClick: () -> Unit,
    val onContinueWithoutAccount: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
)
