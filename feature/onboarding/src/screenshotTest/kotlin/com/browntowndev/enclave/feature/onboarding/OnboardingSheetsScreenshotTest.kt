package com.browntowndev.enclave.feature.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.feature.onboarding.steps.ApiProviderConfigureStep
import com.browntowndev.enclave.feature.onboarding.steps.MediaConfigureStep
import com.browntowndev.enclave.feature.onboarding.steps.TtsConfigureSheetContent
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

/**
 * Goldens for the onboarding configure surfaces, both families x Light + Dark:
 * the BYOK full-screen configure step (ENC-724, replaces the API sheet) and
 * the media configure step (ENC-725) and the TTS sheet body staged on the
 * shared ENC-444 harness.
 */

// --- ApiProvider configure step ---------------------------------------------
// Full-screen step (ENC-724) replaces the old ApiProvider configure sheet:
// the shared Settings BYOK forms in a scrolling body with pinned CONFIRM.

@PreviewTest
@Preview(name = "OnboardingApiConfigure Tonal Light", showBackground = true)
@Composable
fun OnboardingApiConfigureTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingApiConfigureSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingApiConfigure Tonal Dark", showBackground = true)
@Composable
fun OnboardingApiConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingApiConfigureSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingApiConfigure Neo Light", showBackground = true)
@Composable
fun OnboardingApiConfigureNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingApiConfigureSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingApiConfigure Neo Dark", showBackground = true)
@Composable
fun OnboardingApiConfigureNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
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

// --- Media configure step ---------------------------------------------------
// Full-screen step (ENC-725) replaces the old media configure sheet: the
// shared Settings media form with a pinned save footer.

@PreviewTest
@Preview(name = "OnboardingMediaConfigure Tonal Light", showBackground = true)
@Composable
fun OnboardingMediaConfigureTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingMediaConfigureSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaConfigure Tonal Dark", showBackground = true)
@Composable
fun OnboardingMediaConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingMediaConfigureSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaConfigure Neo Light", showBackground = true)
@Composable
fun OnboardingMediaConfigureNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingMediaConfigureSample()
    }
}

@PreviewTest
@Preview(name = "OnboardingMediaConfigure Neo Dark", showBackground = true)
@Composable
fun OnboardingMediaConfigureNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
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
                    MediaConfigureCallbacks(
                        onAssetChange = {},
                        onApiKeyChange = {},
                        onConfirm = {},
                        onCapabilitySelected = {},
                        discoveryCallbacks =
                            ModelDiscoveryFieldCallbacks(
                                onFetchModels = {},
                                onUpdateSearchQuery = {},
                                onToggleProviderFilter = {},
                                onClearProviderFilters = {},
                                onUpdateSortOption = {},
                            ),
                    ),
            ),
        onConfirm = {},
        onBack = {},
    )
}
