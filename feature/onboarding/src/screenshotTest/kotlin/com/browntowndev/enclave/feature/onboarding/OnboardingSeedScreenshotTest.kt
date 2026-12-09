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
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.feature.onboarding.steps.CompletionStep

/** Seed goldens for :feature:onboarding — completion step leaf (ENC-447). */
@PreviewTest
@Preview(name = "OnboardingSeed Tonal Light", showBackground = true)
@Composable
fun OnboardingSeedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingSeedStep()
    }
}

@PreviewTest
@Preview(name = "OnboardingSeed Tonal Dark", showBackground = true)
@Composable
fun OnboardingSeedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingSeedStep()
    }
}

@PreviewTest
@Preview(name = "OnboardingSeed Neo Light", showBackground = true)
@Composable
fun OnboardingSeedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingSeedStep()
    }
}

@PreviewTest
@Preview(name = "OnboardingSeed Neo Dark", showBackground = true)
@Composable
fun OnboardingSeedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingSeedStep()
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
