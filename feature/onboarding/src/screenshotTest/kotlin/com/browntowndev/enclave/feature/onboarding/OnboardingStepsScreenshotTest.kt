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
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi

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
        OnboardingModelChoiceSample(selectedModelChoice = ModelChoice.LOCAL)
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceLocal Tonal Dark", showBackground = true)
@Composable
fun OnboardingModelChoiceLocalTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingModelChoiceSample(selectedModelChoice = ModelChoice.LOCAL)
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceLocal Neo Light", showBackground = true)
@Composable
fun OnboardingModelChoiceLocalNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingModelChoiceSample(selectedModelChoice = ModelChoice.LOCAL)
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceLocal Neo Dark", showBackground = true)
@Composable
fun OnboardingModelChoiceLocalNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingModelChoiceSample(selectedModelChoice = ModelChoice.LOCAL)
    }
}

// --- ModelChoiceStep: API provider selected + configured -------------------

@PreviewTest
@Preview(name = "OnboardingModelChoiceApi Tonal Light", showBackground = true)
@Composable
fun OnboardingModelChoiceApiTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingModelChoiceSample(
            selectedModelChoice = ModelChoice.API,
            selectedProvider = ApiProviderUi.OPENROUTER,
            apiModelAssetDraft =
                ApiModelAssetUi(
                    credentialsId = "",
                    displayName = "OpenRouter",
                    provider = ApiProviderUi.OPENROUTER,
                    baseUrl = "https://openrouter.ai/api/v1",
                    credentialAlias = "",
                    configurations = emptyList(),
                ),
            apiModelPresetDraft =
                ApiModelConfigUi(displayName = "Creative", modelId = "openrouter/gpt-4o"),
            apiModelDiscovery =
                ApiModelDiscoveryUiState(
                    models = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
                ),
            apiKey = "sk-test",
        )
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceApi Tonal Dark", showBackground = true)
@Composable
fun OnboardingModelChoiceApiTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingModelChoiceSample(
            selectedModelChoice = ModelChoice.API,
            selectedProvider = ApiProviderUi.OPENROUTER,
            apiModelAssetDraft =
                ApiModelAssetUi(
                    credentialsId = "",
                    displayName = "OpenRouter",
                    provider = ApiProviderUi.OPENROUTER,
                    baseUrl = "https://openrouter.ai/api/v1",
                    credentialAlias = "",
                    configurations = emptyList(),
                ),
            apiModelPresetDraft =
                ApiModelConfigUi(displayName = "Creative", modelId = "openrouter/gpt-4o"),
            apiModelDiscovery =
                ApiModelDiscoveryUiState(
                    models = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
                ),
            apiKey = "sk-test",
        )
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceApi Neo Light", showBackground = true)
@Composable
fun OnboardingModelChoiceApiNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingModelChoiceSample(
            selectedModelChoice = ModelChoice.API,
            selectedProvider = ApiProviderUi.OPENROUTER,
            apiModelAssetDraft =
                ApiModelAssetUi(
                    credentialsId = "",
                    displayName = "OpenRouter",
                    provider = ApiProviderUi.OPENROUTER,
                    baseUrl = "https://openrouter.ai/api/v1",
                    credentialAlias = "",
                    configurations = emptyList(),
                ),
            apiModelPresetDraft =
                ApiModelConfigUi(displayName = "Creative", modelId = "openrouter/gpt-4o"),
            apiModelDiscovery =
                ApiModelDiscoveryUiState(
                    models = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
                ),
            apiKey = "sk-test",
        )
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceApi Neo Dark", showBackground = true)
@Composable
fun OnboardingModelChoiceApiNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingModelChoiceSample(
            selectedModelChoice = ModelChoice.API,
            selectedProvider = ApiProviderUi.OPENROUTER,
            apiModelAssetDraft =
                ApiModelAssetUi(
                    credentialsId = "",
                    displayName = "OpenRouter",
                    provider = ApiProviderUi.OPENROUTER,
                    baseUrl = "https://openrouter.ai/api/v1",
                    credentialAlias = "",
                    configurations = emptyList(),
                ),
            apiModelPresetDraft =
                ApiModelConfigUi(displayName = "Creative", modelId = "openrouter/gpt-4o"),
            apiModelDiscovery =
                ApiModelDiscoveryUiState(
                    models = listOf(DiscoveredApiModelUi(modelId = "openrouter/gpt-4o")),
                ),
            apiKey = "sk-test",
        )
    }
}

// --- ModelChoiceStep: set up later selected --------------------------------

@PreviewTest
@Preview(name = "OnboardingModelChoiceLater Tonal Light", showBackground = true)
@Composable
fun OnboardingModelChoiceLaterTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingModelChoiceSample(selectedModelChoice = ModelChoice.SET_UP_LATER)
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceLater Tonal Dark", showBackground = true)
@Composable
fun OnboardingModelChoiceLaterTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        OnboardingModelChoiceSample(selectedModelChoice = ModelChoice.SET_UP_LATER)
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceLater Neo Light", showBackground = true)
@Composable
fun OnboardingModelChoiceLaterNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingModelChoiceSample(selectedModelChoice = ModelChoice.SET_UP_LATER)
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceLater Neo Dark", showBackground = true)
@Composable
fun OnboardingModelChoiceLaterNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        OnboardingModelChoiceSample(selectedModelChoice = ModelChoice.SET_UP_LATER)
    }
}

@Composable
private fun OnboardingModelChoiceSample(
    selectedModelChoice: ModelChoice,
    selectedProvider: ApiProviderUi? = null,
    apiModelAssetDraft: ApiModelAssetUi =
        ApiModelAssetUi(
            credentialsId = "",
            displayName = "",
            provider = ApiProviderUi.ANTHROPIC,
            baseUrl = null,
            credentialAlias = "",
            configurations = emptyList(),
        ),
    apiModelPresetDraft: ApiModelConfigUi = ApiModelConfigUi(),
    apiModelDiscovery: ApiModelDiscoveryUiState = ApiModelDiscoveryUiState(),
    apiKey: String = "",
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        ModelChoiceStep(
            selectedModelChoice = selectedModelChoice,
            selectedProvider = selectedProvider,
            apiModelAssetDraft = apiModelAssetDraft,
            apiModelPresetDraft = apiModelPresetDraft,
            apiModelDiscovery = apiModelDiscovery,
            apiModelParameterSupport = ApiModelParameterSupportUi.DEFAULT,
            connectionTestStatus = ApiConnectionTestStatus.IDLE,
            apiKey = apiKey,
            discoveryError = null,
            openRouterEndpointsState = OpenRouterEndpointsUiState(),
            isOpenRouterProvidersSheetOpen = false,
            onModelChoiceSelected = {},
            onProviderSelected = {},
            onApiKeyChanged = {},
            onApiModelAssetFieldChange = {},
            onApiModelConfigFieldChange = {},
            onTestApiProviderConnection = {},
            discoveryCallbacks =
                ModelDiscoveryFieldCallbacks(
                    onFetchModels = {},
                    onUpdateSearchQuery = {},
                    onToggleProviderFilter = {},
                    onClearProviderFilters = {},
                    onUpdateSortOption = {},
                ),
            onShowOpenRouterProvidersSheet = {},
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
            ttsState =
                TtsConfigureUiState(
                    callbacks =
                        TtsConfigureCallbacks.PREVIEW,
                ),
            mediaState =
                MediaConfigureUiState(
                    isConfigured = isMediaConfigured,
                    callbacks =
                        MediaConfigureCallbacks.PREVIEW,
                ),
            onSkipMedia = {},
            onNext = {},
            onPrevious = {},
        )
    }
}
