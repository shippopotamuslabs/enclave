package com.browntowndev.enclave.feature.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.feature.onboarding.steps.ApiProviderConfigureStep
import com.browntowndev.enclave.feature.onboarding.steps.MediaConfigureSheetContent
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

/**
 * Goldens for the onboarding configure surfaces, both families x Light + Dark:
 * the BYOK full-screen configure step (ENC-724, replaces the API sheet) and
 * the TTS/Media sheet bodies staged on the shared ENC-444 harness.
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
