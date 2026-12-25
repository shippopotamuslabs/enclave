package com.browntowndev.enclave.feature.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Preview(name = "OnboardingScreen — Light", showBackground = true)
@Composable
internal fun OnboardingScreenLightPreview() {
    OnboardingScreenPreview(darkTheme = false, uiState = OnboardingUiState(currentStep = 0))
}

@Preview(name = "OnboardingScreen — Dark", showBackground = true)
@Composable
internal fun OnboardingScreenDarkPreview() {
    OnboardingScreenPreview(
        darkTheme = true,
        uiState =
            OnboardingUiState(
                currentStep = 1,
                selectedModelChoice = ModelChoice.LOCAL,
            ),
    )
}

@Composable
private fun OnboardingScreenPreview(
    darkTheme: Boolean,
    uiState: OnboardingUiState,
) {
    EnclaveTheme(darkTheme = darkTheme) {
        OnboardingScreen(
            uiState = uiState,
            onAgeConfirmedChange = {},
            onAutomaticErrorTrackingChange = {},
            onTosReviewedChange = {},
            onTosAcceptedChange = {},
            onNextStep = {},
            onPreviousStep = {},
            ttsState = TtsConfigureUiState(callbacks = TtsConfigureCallbacks.PREVIEW),
            mediaState =
                MediaConfigureUiState(
                    callbacks = MediaConfigureCallbacks.PREVIEW,
                ),
            onSignInWithGoogle = {},
            onContinueWithoutAccount = {},
            onSubscribeClick = {},
            onRefreshEntitlement = {},
            onCompleteOnboarding = {},
        )
    }
}
