package com.browntowndev.enclave.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.onboarding.steps.WelcomeAgeGateStep
import com.browntowndev.enclave.feature.onboarding.steps.WelcomeStepFooter
import com.browntowndev.enclave.feature.onboarding.steps.WelcomeToggleStates

/**
 * Both-family goldens for the migrated welcome age-gate step (ENC-420):
 * typography and colors read through EnclaveThemeAccessor; the unchecked
 * checkbox exercises the outline -> borderSubtle resolver-inverse mapping.
 */
@PreviewTest
@Preview(name = "OnboardingWelcome Tonal Light", showBackground = true)
@Composable
fun OnboardingWelcomeTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingWelcomeSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingWelcome Tonal Dark", showBackground = true)
@Composable
fun OnboardingWelcomeTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingWelcomeSample()
    }
}

@Composable
private fun OnboardingWelcomeSample() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        WelcomeAgeGateStep(
            toggles =
                WelcomeToggleStates(
                ageConfirmed = false,
                onAgeConfirmedChange = {},
                automaticErrorTrackingEnabled = true,
                onAutomaticErrorTrackingChange = {},
                tosReviewed = false,
                onTosReviewedChange = {},
                tosAccepted = false,
                onTosAcceptedChange = {},
                ),
            footer =
                WelcomeStepFooter(
                onNext = {},
                isSaving = false,
                saveError = "Could not save your preferences. Try again.",
                ),
        )
    }
}
