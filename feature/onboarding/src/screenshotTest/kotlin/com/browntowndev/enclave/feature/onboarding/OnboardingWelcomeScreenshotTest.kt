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
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.feature.onboarding.steps.WelcomeAgeGateStep

/**
 * Both-family goldens for the migrated welcome age-gate step (ENC-420):
 * typography and colors read through EnclaveThemeAccessor; the unchecked
 * checkbox exercises the outline -> borderSubtle resolver-inverse mapping.
 */
@PreviewTest
@Preview(name = "OnboardingWelcome Tonal Light", showBackground = true)
@Composable
fun OnboardingWelcomeTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingWelcomeSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingWelcome Tonal Dark", showBackground = true)
@Composable
fun OnboardingWelcomeTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingWelcomeSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingWelcome Neo Light", showBackground = true)
@Composable
fun OnboardingWelcomeNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingWelcomeSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingWelcome Neo Dark", showBackground = true)
@Composable
fun OnboardingWelcomeNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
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
            ageConfirmed = false,
            onAgeConfirmedChange = {},
            automaticErrorTrackingEnabled = true,
            onAutomaticErrorTrackingChange = {},
            tosReviewed = false,
            onTosReviewedChange = {},
            tosAccepted = false,
            onTosAcceptedChange = {},
            onNext = {},
            isSaving = false,
            saveError = "Could not save your preferences. Try again.",
        )
    }
}
