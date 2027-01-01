package com.browntowndev.enclave.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.onboarding.steps.MediaStep
import com.browntowndev.enclave.feature.onboarding.steps.MediaStepCallbacks
import com.browntowndev.enclave.feature.onboarding.steps.PlanStepCallbacks
import com.browntowndev.enclave.feature.onboarding.steps.PlanStepUiState
import com.browntowndev.enclave.feature.onboarding.steps.SignInStepCallbacks
import com.browntowndev.enclave.feature.onboarding.steps.PlanStep
import com.browntowndev.enclave.feature.onboarding.steps.SignInStep

/**
 * Per-step goldens for the onboarding pager steps covered by ENC-440
 * (welcome and completion steps already have ENC-420/ENC-447 suites):
 * production step composables rendered directly, both families x
 * Light + Dark. Cards, selection borders, and typography all read the
 * spec through EnclaveThemeAccessor.
 */

// --- MediaStep: nothing configured ------------------------------------------

@PreviewTest
@Preview(name = "OnboardingMedia Tonal Light", showBackground = true)
@Composable
fun OnboardingMediaTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingMediaSample(isTtsConfigured = false, isMediaConfigured = false)
    }
}

@PreviewTest
@Preview(name = "OnboardingMedia Tonal Dark", showBackground = true)
@Composable
fun OnboardingMediaTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingMediaSample(isTtsConfigured = false, isMediaConfigured = false)
    }
}

// --- MediaStep: TTS configured ----------------------------------------------

@PreviewTest
@Preview(name = "OnboardingMediaConfigured Tonal Light", showBackground = true)
@Composable
fun OnboardingMediaConfiguredTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingMediaSample(isTtsConfigured = true, isMediaConfigured = false)
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaConfigured Tonal Dark", showBackground = true)
@Composable
fun OnboardingMediaConfiguredTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingMediaSample(isTtsConfigured = true, isMediaConfigured = false)
    }
}

// --- MediaStep: media (image) overridden, music still Included (ENC-1376) --

@PreviewTest
@Preview(name = "OnboardingMediaOverride Tonal Light", showBackground = true)
@Composable
fun OnboardingMediaOverrideTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingMediaSample(isTtsConfigured = false, isMediaConfigured = true)
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaOverride Tonal Dark", showBackground = true)
@Composable
fun OnboardingMediaOverrideTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingMediaSample(isTtsConfigured = false, isMediaConfigured = true)
    }
}

// --- MediaStep: music overridden, image still Included (ENC-1376 D9) ------

@PreviewTest
@Preview(name = "OnboardingMediaMusicOverride Tonal Light", showBackground = true)
@Composable
fun OnboardingMediaMusicOverrideTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingMediaSample(
            isTtsConfigured = false,
            isMediaConfigured = true,
            mediaCapability = MediaCapabilityUi.MUSIC,
            mediaDisplayName = "Beats",
        )
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaMusicOverride Tonal Dark", showBackground = true)
@Composable
fun OnboardingMediaMusicOverrideTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingMediaSample(
            isTtsConfigured = false,
            isMediaConfigured = true,
            mediaCapability = MediaCapabilityUi.MUSIC,
            mediaDisplayName = "Beats",
        )
    }
}

// --- MediaStep: blank asset name falls back to the provider label (D9) -----

@PreviewTest
@Preview(name = "OnboardingMediaFallbackName Tonal Light", showBackground = true)
@Composable
fun OnboardingMediaFallbackNameTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingMediaSample(
            isTtsConfigured = false,
            isMediaConfigured = true,
            mediaDisplayName = "",
        )
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaFallbackName Tonal Dark", showBackground = true)
@Composable
fun OnboardingMediaFallbackNameTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingMediaSample(
            isTtsConfigured = false,
            isMediaConfigured = true,
            mediaDisplayName = "",
        )
    }
}

@Composable
private fun OnboardingMediaSample(
    isTtsConfigured: Boolean,
    isMediaConfigured: Boolean,
    mediaCapability: MediaCapabilityUi = MediaCapabilityUi.IMAGE,
    mediaDisplayName: String = "Studio",
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        MediaStep(
            ttsState =
                TtsConfigureUiState(
                    isConfigured = isTtsConfigured,
                    draft =
                        TtsProviderAssetUi(
                            displayName = "Sarah",
                            provider = ApiProviderUi.XAI,
                        ),
                    callbacks =
                        TtsConfigureCallbacks.PREVIEW,
                ),
            mediaState =
                MediaConfigureUiState(
                    draft =
                        MediaProviderAssetUi(
                            displayName = mediaDisplayName,
                            provider = ApiProviderUi.OPENAI,
                            capability = mediaCapability,
                        ),
                    isConfigured = isMediaConfigured,
                    callbacks =
                        MediaConfigureCallbacks.PREVIEW,
                ),
            callbacks =
                MediaStepCallbacks(
                onNext = {},
                onPrevious = {},
                ),
        )
    }
}

// --- SignInStep (ENC-588): signed out ---------------------------------------

@PreviewTest
@Preview(name = "OnboardingSignIn Tonal Light", showBackground = true)
@Composable
fun OnboardingSignInTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingSignInSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingSignIn Tonal Dark", showBackground = true)
@Composable
fun OnboardingSignInTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingSignInSample()
    }
}

@Composable
private fun OnboardingSignInSample() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        SignInStep(
            signInState = OnboardingSignInUi.SIGNED_OUT,
            signInError = null,
            callbacks =
                SignInStepCallbacks(
                onSignInClick = {},
                onNext = {},
                onPrevious = {},
                ),
        )
    }
}

// --- PlanStep (ENC-588): not entitled ---------------------------------------

@PreviewTest
@Preview(name = "OnboardingPlan Tonal Light", showBackground = true)
@Composable
fun OnboardingPlanTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingPlanSample(planState = OnboardingPlanUi.NOT_ENTITLED)
    }
}

@PreviewTest
@Preview(name = "OnboardingPlan Tonal Dark", showBackground = true)
@Composable
fun OnboardingPlanTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingPlanSample(planState = OnboardingPlanUi.ENTITLED)
    }
}

// --- PlanStep (ENC-1453): checking (UNKNOWN) and error bodies ---------------

@PreviewTest
@Preview(name = "OnboardingPlanUnknown Tonal Light", showBackground = true)
@Composable
fun OnboardingPlanUnknownTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingPlanSample(planState = OnboardingPlanUi.UNKNOWN)
    }
}

@PreviewTest
@Preview(name = "OnboardingPlanError Tonal Dark", showBackground = true)
@Composable
fun OnboardingPlanErrorTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingPlanSample(planState = OnboardingPlanUi.ERROR)
    }
}

@Composable
private fun OnboardingPlanSample(planState: OnboardingPlanUi) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        PlanStep(
            state =
                PlanStepUiState(
                    planState = planState,
                    isRefreshingPlan = false,
                    isStartingCheckout = false,
                    checkoutErrorMessage = null,
                ),
            callbacks =
                PlanStepCallbacks(
                onSubscribeClick = {},
                onRefreshClick = {},
                onNext = {},
                onPrevious = {},
                ),
        )
    }
}
