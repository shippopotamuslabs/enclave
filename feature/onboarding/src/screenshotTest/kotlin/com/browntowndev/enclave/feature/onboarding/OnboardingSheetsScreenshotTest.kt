package com.browntowndev.enclave.feature.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.feature.onboarding.steps.ApiProviderConfigureSheetContent
import com.browntowndev.enclave.feature.onboarding.steps.MediaConfigureSheetContent
import com.browntowndev.enclave.feature.onboarding.steps.TtsConfigureSheetContent
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi

/**
 * Staged-sheet goldens for the three onboarding configure sheets (ENC-440):
 * production sheet bodies (extracted `*SheetContent` composables) staged on
 * the shared ENC-444 harness, both families x Light + Dark. The live
 * `EnclaveModalBottomSheet` wrapper records blank in the preview harness,
 * so staging pins the same sheet chrome the wrapper passes.
 */

// --- ApiProvider configure sheet --------------------------------------------

@PreviewTest
@Preview(name = "OnboardingApiSheet Tonal Light", showBackground = true)
@Composable
fun OnboardingApiSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingApiSheetSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingApiSheet Tonal Dark", showBackground = true)
@Composable
fun OnboardingApiSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingApiSheetSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingApiSheet Neo Light", showBackground = true)
@Composable
fun OnboardingApiSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingApiSheetSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingApiSheet Neo Dark", showBackground = true)
@Composable
fun OnboardingApiSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingApiSheetSample()
    }
}

@Composable
private fun OnboardingApiSheetSample() {
    EnclaveStagedSheet {
        ApiProviderConfigureSheetContent(
            provider = ApiProviderUi.OPENROUTER,
            apiKey = "sk-test",
            baseUrl = "",
            discoveredModels =
                listOf(
                    DiscoveredApiModelUi(modelId = "openrouter/gpt-4o"),
                    DiscoveredApiModelUi(modelId = "openrouter/claude-sonnet"),
                ),
            selectedModelId = "openrouter/gpt-4o",
            isDiscoveringModels = false,
            discoveryError = null,
            onApiKeyChanged = {},
            onBaseUrlChanged = {},
            onDiscoverModels = {},
            onModelSelected = {},
            onDismiss = {},
            onSave = {},
        )
    }
}

// --- TTS configure sheet -----------------------------------------------------

@PreviewTest
@Preview(name = "OnboardingTtsSheet Tonal Light", showBackground = true)
@Composable
fun OnboardingTtsSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingTtsSheetSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingTtsSheet Tonal Dark", showBackground = true)
@Composable
fun OnboardingTtsSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingTtsSheetSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingTtsSheet Neo Light", showBackground = true)
@Composable
fun OnboardingTtsSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingTtsSheetSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingTtsSheet Neo Dark", showBackground = true)
@Composable
fun OnboardingTtsSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingTtsSheetSample()
    }
}

@Composable
private fun OnboardingTtsSheetSample() {
    EnclaveStagedSheet {
        TtsConfigureSheetContent(
            onDismiss = {},
            onSave = {},
        )
    }
}

// --- Media configure sheet ---------------------------------------------------

@PreviewTest
@Preview(name = "OnboardingMediaSheet Tonal Light", showBackground = true)
@Composable
fun OnboardingMediaSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingMediaSheetSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaSheet Tonal Dark", showBackground = true)
@Composable
fun OnboardingMediaSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingMediaSheetSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaSheet Neo Light", showBackground = true)
@Composable
fun OnboardingMediaSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingMediaSheetSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaSheet Neo Dark", showBackground = true)
@Composable
fun OnboardingMediaSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingMediaSheetSample()
    }
}

@Composable
private fun OnboardingMediaSheetSample() {
    EnclaveStagedSheet {
        MediaConfigureSheetContent(
            initialCapability = MediaTypeUi.IMAGE,
            onDismiss = {},
            onSave = {},
        )
    }
}
