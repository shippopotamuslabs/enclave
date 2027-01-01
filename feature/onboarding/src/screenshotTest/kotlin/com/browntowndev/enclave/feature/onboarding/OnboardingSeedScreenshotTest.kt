package com.browntowndev.enclave.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.onboarding.steps.CompletionStep

/** Seed goldens for :feature:onboarding — completion step leaf (ENC-447). */
@PreviewTest
@Preview(name = "OnboardingSeed Tonal Light", showBackground = true)
@Composable
fun OnboardingSeedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingSeedStep()
    }
}

@PreviewTest
@Preview(name = "OnboardingSeed Tonal Dark", showBackground = true)
@Composable
fun OnboardingSeedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingSeedStep()
    }
}

// ENC-1455: visibility-timeout failure state (error copy + Retry action).
@PreviewTest
@Preview(name = "OnboardingSeedFailure Tonal Light", showBackground = true)
@Composable
fun OnboardingSeedFailureTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingSeedFailureStep()
    }
}

@PreviewTest
@Preview(name = "OnboardingSeedFailure Tonal Dark", showBackground = true)
@Composable
fun OnboardingSeedFailureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingSeedFailureStep()
    }
}

@Composable
private fun OnboardingSeedStep() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
    ) {
        CompletionStep(
            isSaving = false,
            saveError = null,
            onCompleteOnboarding = {},
            onPrevious = {},
        )
    }
}

@Composable
private fun OnboardingSeedFailureStep() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
    ) {
        CompletionStep(
            isSaving = false,
            saveError = PROVIDED_VISIBILITY_TIMEOUT_MESSAGE,
            onCompleteOnboarding = {},
            onPrevious = {},
        )
    }
}
