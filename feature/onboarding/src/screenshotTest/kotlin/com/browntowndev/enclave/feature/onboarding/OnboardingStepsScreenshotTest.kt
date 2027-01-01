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
import com.browntowndev.enclave.feature.onboarding.steps.MediaStep
import com.browntowndev.enclave.feature.onboarding.steps.MediaStepCallbacks
import com.browntowndev.enclave.feature.onboarding.steps.PlanStepCallbacks
import com.browntowndev.enclave.feature.onboarding.steps.SignInStepCallbacks
import com.browntowndev.enclave.feature.onboarding.steps.PlanStep
import com.browntowndev.enclave.feature.onboarding.steps.SignInStep
import com.browntowndev.enclave.feature.onboarding.steps.ConfigureStepCallbacks
import com.browntowndev.enclave.feature.onboarding.steps.ConfigureStepState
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
    EnclaveTheme(darkTheme = false) {
        OnboardingModelChoiceSample(selectedModelChoice = ModelChoice.LOCAL)
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceLocal Tonal Dark", showBackground = true)
@Composable
fun OnboardingModelChoiceLocalTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingModelChoiceSample(selectedModelChoice = ModelChoice.LOCAL)
    }
}

// --- ModelChoiceStep: API provider selected + configured -------------------

@PreviewTest
@Preview(name = "OnboardingModelChoiceApi Tonal Light", showBackground = true)
@Composable
fun OnboardingModelChoiceApiTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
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
    EnclaveTheme(darkTheme = true) {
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
    EnclaveTheme(darkTheme = false) {
        OnboardingModelChoiceSample(selectedModelChoice = ModelChoice.SET_UP_LATER)
    }
}

@PreviewTest
@Preview(name = "OnboardingModelChoiceLater Tonal Dark", showBackground = true)
@Composable
fun OnboardingModelChoiceLaterTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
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
            configureState =
                ConfigureStepState(
                    asset = apiModelAssetDraft,
                    preset = apiModelPresetDraft,
                    discovery = apiModelDiscovery,
                    parameterSupport = ApiModelParameterSupportUi.DEFAULT,
                    connectionTestStatus = ApiConnectionTestStatus.IDLE,
                    apiKey = apiKey,
                    discoveryError = null,
                    openRouterEndpointsState = OpenRouterEndpointsUiState(),
                    isOpenRouterProvidersSheetOpen = false,
                ),
            onModelChoiceSelected = {},
            onProviderSelected = {},
            configureCallbacks =
                ConfigureStepCallbacks(
                    onApiKeyChange = {},
                    onAssetChange = {},
                    onConfigChange = {},
                    onTestConnection = {},
                    discoveryCallbacks = ModelDiscoveryFieldCallbacks(
                    onFetchModels = {},
                    onUpdateSearchQuery = {},
                    onToggleProviderFilter = {},
                    onClearProviderFilters = {},
                    onUpdateSortOption = {},
                ),
                    onShowOpenRouterProvidersSheet = {},
                    onConfirm = {},
                    onBack = {},
                    onNavigateToCustomHeaders = {},
                ),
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
                onContinueWithoutAccount = {},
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

@Composable
private fun OnboardingPlanSample(planState: OnboardingPlanUi) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        PlanStep(
            planState = planState,
            isRefreshingPlan = false,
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
