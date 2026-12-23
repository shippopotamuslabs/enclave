package com.browntowndev.enclave.feature.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.onboarding.steps.ApiProviderConfigureStep
import com.browntowndev.enclave.feature.onboarding.steps.MediaConfigureStep
import com.browntowndev.enclave.feature.onboarding.steps.TtsConfigureStep
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaTaskUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi

/**
 * Goldens for the onboarding configure surfaces, both families x Light + Dark:
 * the BYOK full-screen configure step (ENC-724, replaces the API sheet) and
 * the media (ENC-725) and TTS (ENC-727) configure steps.
 */

// --- ApiProvider configure step ---------------------------------------------
// Full-screen step (ENC-724) replaces the old ApiProvider configure sheet:
// the shared Settings BYOK forms in a scrolling body with pinned CONFIRM.

@PreviewTest
@Preview(name = "OnboardingApiConfigure Tonal Light", showBackground = true)
@Composable
fun OnboardingApiConfigureTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingApiConfigureSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingApiConfigure Tonal Dark", showBackground = true)
@Composable
fun OnboardingApiConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingApiConfigureSample()
    }
}

@Composable
private fun OnboardingApiConfigureSample() {
    ApiProviderConfigureStep(
        asset =
            ApiModelAssetUi(
                credentialsId = "",
                displayName = "OpenRouter",
                provider = ApiProviderUi.OPENROUTER,
                baseUrl = "https://openrouter.ai/api/v1",
                credentialAlias = "",
                configurations = emptyList(),
            ),
        preset =
            ApiModelConfigUi(
                displayName = "Creative",
                modelId = "openrouter/gpt-4o",
                contextWindow = "128000",
            ),
        parameterSupport = ApiModelParameterSupportUi.DEFAULT,
        discovery =
            ApiModelDiscoveryUiState(
                models =
                    listOf(
                        DiscoveredApiModelUi(modelId = "openrouter/gpt-4o", name = "GPT-4o", contextWindowTokens = 128000),
                        DiscoveredApiModelUi(modelId = "openrouter/claude-sonnet", name = "Claude Sonnet"),
                    ),
            ),
        connectionTestStatus = ApiConnectionTestStatus.IDLE,
        apiKey = "sk-test",
        discoveryError = null,
        openRouterEndpointsState = OpenRouterEndpointsUiState(),
        isOpenRouterProvidersSheetOpen = false,
        discoveryCallbacks =
            ModelDiscoveryFieldCallbacks(
                onFetchModels = {},
                onUpdateSearchQuery = {},
                onToggleProviderFilter = {},
                onClearProviderFilters = {},
                onUpdateSortOption = {},
            ),
        onAssetChange = {},
        onApiKeyChange = {},
        onConfigChange = {},
        onTestConnection = {},
        onShowOpenRouterProvidersSheet = {},
        onConfirm = {},
        onBack = {},
    )
}

// --- TTS configure step -----------------------------------------------------
// Full-screen step (ENC-727) replaces the old TTS configure sheet: the
// shared Settings TTS form with a pinned save footer.

@PreviewTest
@Preview(name = "OnboardingTtsConfigure Tonal Light", showBackground = true)
@Composable
fun OnboardingTtsConfigureTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingTtsConfigureSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingTtsConfigure Tonal Dark", showBackground = true)
@Composable
fun OnboardingTtsConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingTtsConfigureSample()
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
        OnboardingMediaConfigureSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaConfigure Tonal Dark", showBackground = true)
@Composable
fun OnboardingMediaConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingMediaConfigureSample()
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
