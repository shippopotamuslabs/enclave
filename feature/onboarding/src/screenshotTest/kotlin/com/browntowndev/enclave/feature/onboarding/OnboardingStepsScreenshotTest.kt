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
import com.browntowndev.enclave.feature.onboarding.steps.MediaStep
import com.browntowndev.enclave.feature.onboarding.steps.ModelChoiceStep
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi

/**
 * Per-step goldens for the onboarding pager steps covered by ENC-440
 * (welcome and completion steps already have ENC-420/ENC-447 suites):
 * production step composables rendered directly, both families x
 * Light + Dark. Cards, selection borders, and typography all read the
 * spec through EnclaveThemeAccessor.
 */

// --- ModelChoiceStep: local model selected ---------------------------------

@PreviewTest
@Preview(name = "OnboardingModelChoiceLocal Tonal Light", showBackground = true)
@Composable
fun OnboardingModelChoiceLocalTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingModelChoiceLocalSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceLocal Tonal Dark", showBackground = true)
@Composable
fun OnboardingModelChoiceLocalTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingModelChoiceLocalSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceLocal Neo Light", showBackground = true)
@Composable
fun OnboardingModelChoiceLocalNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingModelChoiceLocalSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceLocal Neo Dark", showBackground = true)
@Composable
fun OnboardingModelChoiceLocalNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingModelChoiceLocalSample()
    }
}

@Composable
private fun OnboardingModelChoiceLocalSample() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        ModelChoiceStep(
            selectedModelChoice = ModelChoice.LOCAL,
            selectedProvider = null,
            apiKey = "",
            baseUrl = "",
            discoveredModels = emptyList(),
            selectedModelId = "",
            isDiscoveringModels = false,
            discoveryError = null,
            onModelChoiceSelected = {},
            onProviderSelected = {},
            onApiKeyChanged = {},
            onBaseUrlChanged = {},
            onDiscoverModels = {},
            onModelSelected = {},
            onNext = {},
            onPrevious = {},
        )
    }
}

// --- ModelChoiceStep: API provider selected + configured -------------------

@PreviewTest
@Preview(name = "OnboardingModelChoiceApi Tonal Light", showBackground = true)
@Composable
fun OnboardingModelChoiceApiTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingModelChoiceApiSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceApi Tonal Dark", showBackground = true)
@Composable
fun OnboardingModelChoiceApiTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingModelChoiceApiSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceApi Neo Light", showBackground = true)
@Composable
fun OnboardingModelChoiceApiNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingModelChoiceApiSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceApi Neo Dark", showBackground = true)
@Composable
fun OnboardingModelChoiceApiNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingModelChoiceApiSample()
    }
}

@Composable
private fun OnboardingModelChoiceApiSample() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        ModelChoiceStep(
            selectedModelChoice = ModelChoice.API,
            selectedProvider = ApiProviderUi.OPENROUTER,
            apiKey = "sk-test",
            baseUrl = "",
            discoveredModels = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
            selectedModelId = "openrouter/gpt-4o",
            isDiscoveringModels = false,
            discoveryError = null,
            onModelChoiceSelected = {},
            onProviderSelected = {},
            onApiKeyChanged = {},
            onBaseUrlChanged = {},
            onDiscoverModels = {},
            onModelSelected = {},
            onNext = {},
            onPrevious = {},
        )
    }
}

// --- MediaStep: nothing configured ------------------------------------------

@PreviewTest
@Preview(name = "OnboardingMedia Tonal Light", showBackground = true)
@Composable
fun OnboardingMediaTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingMediaSample(isTtsConfigured = false, isMediaConfigured = false)
    }
}

@PreviewTest
@Preview(name = "OnboardingMedia Tonal Dark", showBackground = true)
@Composable
fun OnboardingMediaTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingMediaSample(isTtsConfigured = false, isMediaConfigured = false)
    }
}

@PreviewTest
@Preview(name = "OnboardingMedia Neo Light", showBackground = true)
@Composable
fun OnboardingMediaNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingMediaSample(isTtsConfigured = false, isMediaConfigured = false)
    }
}

@PreviewTest
@Preview(name = "OnboardingMedia Neo Dark", showBackground = true)
@Composable
fun OnboardingMediaNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingMediaSample(isTtsConfigured = false, isMediaConfigured = false)
    }
}

// --- MediaStep: TTS configured ----------------------------------------------

@PreviewTest
@Preview(name = "OnboardingMediaConfigured Tonal Light", showBackground = true)
@Composable
fun OnboardingMediaConfiguredTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingMediaSample(isTtsConfigured = true, isMediaConfigured = false)
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaConfigured Tonal Dark", showBackground = true)
@Composable
fun OnboardingMediaConfiguredTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingMediaSample(isTtsConfigured = true, isMediaConfigured = false)
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaConfigured Neo Light", showBackground = true)
@Composable
fun OnboardingMediaConfiguredNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingMediaSample(isTtsConfigured = true, isMediaConfigured = false)
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaConfigured Neo Dark", showBackground = true)
@Composable
fun OnboardingMediaConfiguredNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingMediaSample(isTtsConfigured = true, isMediaConfigured = false)
    }
}

@Composable
private fun OnboardingMediaSample(
    isTtsConfigured: Boolean,
    isMediaConfigured: Boolean,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        MediaStep(
            isTtsConfigured = isTtsConfigured,
            isMediaConfigured = isMediaConfigured,
            onSaveTtsProvider = {},
            onSaveMediaProvider = {},
            onSkipMedia = {},
            onNext = {},
            onPrevious = {},
        )
    }
}
