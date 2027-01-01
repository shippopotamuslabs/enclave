package com.browntowndev.enclave.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.onboarding.steps.MediaConfigureStep
import com.browntowndev.enclave.feature.onboarding.steps.TtsConfigureStep
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaTaskUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi

/**
 * Goldens for the onboarding configure surfaces, both families x Light + Dark:
 * the media (ENC-725) and TTS (ENC-727) configure steps.
 */

// The configure steps paint no background; production hosts them under
// OnboardingScreen's EnclaveScaffold (surfaceBase). Mirror that here, as
// the sibling onboarding harnesses do, or dark goldens render light text
// on the preview's white showBackground.
@Composable
private fun OnboardingSheetsSample(content: @Composable () -> Unit) {
    // LocalContentColor mirrors the app-root EnclaveScaffold; previews
    // have no enclosing content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(EnclaveThemeAccessor.colors.surfaceBase),
        ) {
            content()
        }
    }
}


// --- TTS configure step -----------------------------------------------------
// Full-screen step (ENC-727) replaces the old TTS configure sheet: the
// shared Settings TTS form with a pinned save footer.

@PreviewTest
@Preview(name = "OnboardingTtsConfigure Tonal Light", showBackground = true)
@Composable
fun OnboardingTtsConfigureTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingSheetsSample { OnboardingTtsConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "OnboardingTtsConfigure Tonal Dark", showBackground = true)
@Composable
fun OnboardingTtsConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingSheetsSample { OnboardingTtsConfigureSample() }
    }
}

@Composable
private fun OnboardingTtsConfigureSample() {
    TtsConfigureStep(
        ttsState =
            TtsConfigureUiState(
                draft =
                    TtsProviderAssetUi(
                        displayName = "My xAI TTS",
                        provider = ApiProviderUi.XAI,
                        voiceName = "eve",
                    ),
                discovery =
                    ApiModelDiscoveryUiState(
                        models =
                            listOf(
                                DiscoveredApiModelUi(modelId = "gemini-3.1-flash-tts-preview", name = "Gemini TTS"),
                            ),
                    ),
                apiKey = "sk-test",
                callbacks =
                    TtsConfigureCallbacks.PREVIEW,
            ),
        onConfirm = {},
        onBack = {},
    )
}

// --- Media configure step ---------------------------------------------------
// Full-screen step (ENC-725) replaces the old media configure sheet: the
// shared Settings media form with a pinned save footer.

@PreviewTest
@Preview(name = "OnboardingMediaConfigure Tonal Light", showBackground = true)
@Composable
fun OnboardingMediaConfigureTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingSheetsSample { OnboardingMediaConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaConfigure Tonal Dark", showBackground = true)
@Composable
fun OnboardingMediaConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingSheetsSample { OnboardingMediaConfigureSample() }
    }
}

@Composable
private fun OnboardingMediaConfigureSample() {
    MediaConfigureStep(
        mediaState =
            MediaConfigureUiState(
                draft =
                    MediaProviderAssetUi(
                        displayName = "OpenAI Images",
                        provider = ApiProviderUi.OPENAI,
                        capability = MediaCapabilityUi.IMAGE,
                        tasks = setOf(MediaTaskUi.TEXT_TO_IMAGE),
                        modelName = "dall-e-3",
                    ),
                discovery =
                    ApiModelDiscoveryUiState(
                        models =
                            listOf(
                                DiscoveredApiModelUi(
                                    modelId = "dall-e-3",
                                    name = "DALL-E 3",
                                    tasks = setOf(MediaTaskUi.TEXT_TO_IMAGE),
                                ),
                            ),
                    ),
                apiKey = "sk-test",
                callbacks =
                    MediaConfigureCallbacks.PREVIEW,
            ),
        onConfirm = {},
        onBack = {},
    )
}
