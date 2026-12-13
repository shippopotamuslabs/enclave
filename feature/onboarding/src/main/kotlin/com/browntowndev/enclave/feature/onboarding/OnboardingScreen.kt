package com.browntowndev.enclave.feature.onboarding

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.onboarding.steps.CompletionStep
import com.browntowndev.enclave.feature.onboarding.steps.MediaStep
import com.browntowndev.enclave.feature.onboarding.steps.ModelChoiceStep
import com.browntowndev.enclave.feature.onboarding.steps.WelcomeAgeGateStep

private const val FULL_ONBOARDING_STEP_COUNT = 4
private const val RESTORED_ONBOARDING_STEP_COUNT = 1

@Suppress("UnusedParameter", "LongParameterList")
@Composable
fun OnboardingScreen(
    uiState: OnboardingUiState,
    onAgeConfirmedChange: (Boolean) -> Unit,
    onAutomaticErrorTrackingChange: (Boolean) -> Unit,
    onTosReviewedChange: (Boolean) -> Unit,
    onTosAcceptedChange: (Boolean) -> Unit,
    onNextStep: () -> Unit,
    onPreviousStep: () -> Unit,
    onModelChoiceSelected: (ModelChoice) -> Unit,
    onProviderSelected: (ApiProviderUi) -> Unit,
    onApiKeyChanged: (String) -> Unit,
    onApiModelAssetFieldChange: (ApiModelAssetUi) -> Unit,
    onApiModelConfigFieldChange: (ApiModelConfigUi) -> Unit,
    onTestApiProviderConnection: () -> Unit,
    discoveryCallbacks: ModelDiscoveryFieldCallbacks,
    onShowOpenRouterProvidersSheet: (Boolean) -> Unit,
    onSkipMedia: () -> Unit,
    onTtsAssetFieldChange: (TtsProviderAssetUi) -> Unit,
    onTtsApiKeyChanged: (String) -> Unit,
    onTtsProviderConfirmed: () -> Unit,
    ttsDiscoveryCallbacks: ModelDiscoveryFieldCallbacks,
    onMediaAssetFieldChange: (MediaProviderAssetUi) -> Unit,
    onMediaApiKeyChanged: (String) -> Unit,
    onMediaProviderConfirmed: () -> Unit,
    onMediaCapabilitySelected: (MediaCapabilityUi) -> Unit,
    mediaDiscoveryCallbacks: ModelDiscoveryFieldCallbacks,
    onCompleteOnboarding: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stepCount =
        when (uiState.flowMode) {
            OnboardingFlowModeUi.FULL -> FULL_ONBOARDING_STEP_COUNT
            OnboardingFlowModeUi.RESTORED -> RESTORED_ONBOARDING_STEP_COUNT
        }
    val pagerState =
        rememberPagerState(
            initialPage = uiState.currentStep,
            pageCount = { stepCount },
        )

    // Sync pager to ViewModel currentStep
    LaunchedEffect(uiState.currentStep) {
        if (pagerState.currentPage != uiState.currentStep) {
            pagerState.animateScrollToPage(uiState.currentStep)
        }
    }

    // Canonical ENC-421 scaffold family (ENC-440): spec container via
    // EnclaveScaffold. No topBar by design — onboarding stays chrome-free;
    // the pager content owns its own bottom navigation rows.
    EnclaveScaffold(
        modifier = modifier.fillMaxSize(),
    ) { paddingValues ->
        HorizontalPager(
            state = pagerState,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            userScrollEnabled = false,
        ) { page ->
            when (uiState.flowMode) {
                OnboardingFlowModeUi.RESTORED ->
                    WelcomeAgeGateStep(
                        ageConfirmed = uiState.ageConfirmed,
                        onAgeConfirmedChange = onAgeConfirmedChange,
                        automaticErrorTrackingEnabled = uiState.automaticErrorTrackingEnabled,
                        onAutomaticErrorTrackingChange = onAutomaticErrorTrackingChange,
                        tosReviewed = uiState.tosReviewed,
                        onTosReviewedChange = onTosReviewedChange,
                        tosAccepted = uiState.tosAccepted,
                        onTosAcceptedChange = onTosAcceptedChange,
                        onNext = onNextStep,
                        isSaving = uiState.isSaving,
                        saveError = uiState.saveError,
                        continueButtonText = "GET STARTED",
                        modifier = Modifier.fillMaxSize(),
                    )
                OnboardingFlowModeUi.FULL ->
                    when (page) {
                        0 ->
                            WelcomeAgeGateStep(
                                ageConfirmed = uiState.ageConfirmed,
                                onAgeConfirmedChange = onAgeConfirmedChange,
                                automaticErrorTrackingEnabled = uiState.automaticErrorTrackingEnabled,
                                onAutomaticErrorTrackingChange = onAutomaticErrorTrackingChange,
                                tosReviewed = uiState.tosReviewed,
                                onTosReviewedChange = onTosReviewedChange,
                                tosAccepted = uiState.tosAccepted,
                                onTosAcceptedChange = onTosAcceptedChange,
                                onNext = onNextStep,
                                modifier = Modifier.fillMaxSize(),
                            )
                        1 ->
                            ModelChoiceStep(
                                selectedModelChoice = uiState.selectedModelChoice,
                                selectedProvider = uiState.selectedProvider,
                                apiModelAssetDraft = uiState.apiModelAssetDraft,
                                apiModelPresetDraft = uiState.apiModelPresetDraft,
                                apiModelDiscovery = uiState.apiModelDiscovery,
                                apiModelParameterSupport = uiState.apiModelParameterSupport,
                                connectionTestStatus = uiState.connectionTestStatus,
                                apiKey = uiState.apiKey,
                                discoveryError = uiState.discoveryError,
                                openRouterEndpointsState = uiState.openRouterEndpointsState,
                                isOpenRouterProvidersSheetOpen = uiState.isOpenRouterProvidersSheetOpen,
                                onModelChoiceSelected = onModelChoiceSelected,
                                onProviderSelected = onProviderSelected,
                                onApiKeyChanged = onApiKeyChanged,
                                onApiModelAssetFieldChange = onApiModelAssetFieldChange,
                                onApiModelConfigFieldChange = onApiModelConfigFieldChange,
                                onTestApiProviderConnection = onTestApiProviderConnection,
                                discoveryCallbacks = discoveryCallbacks,
                                onShowOpenRouterProvidersSheet = onShowOpenRouterProvidersSheet,
                                onNext = onNextStep,
                                onPrevious = onPreviousStep,
                                modifier = Modifier.fillMaxSize(),
                            )
                        2 ->
                            MediaStep(
                                isTtsConfigured = uiState.isTtsConfigured,
                                isMediaConfigured = uiState.isMediaConfigured,
                                mediaProviderAssetDraft = uiState.mediaProviderAssetDraft,
                                mediaDiscovery = uiState.mediaDiscovery,
                                mediaApiKey = uiState.mediaApiKey,
                                mediaDiscoveryError = uiState.mediaDiscoveryError,
                                ttsProviderAssetDraft = uiState.ttsProviderAssetDraft,
                                ttsDiscovery = uiState.ttsDiscovery,
                                ttsApiKey = uiState.ttsApiKey,
                                ttsDiscoveryError = uiState.ttsDiscoveryError,
                                onTtsAssetFieldChange = onTtsAssetFieldChange,
                                onTtsApiKeyChanged = onTtsApiKeyChanged,
                                onTtsProviderConfirmed = onTtsProviderConfirmed,
                                ttsDiscoveryCallbacks = ttsDiscoveryCallbacks,
                                onMediaAssetFieldChange = onMediaAssetFieldChange,
                                onMediaApiKeyChanged = onMediaApiKeyChanged,
                                onMediaProviderConfirmed = onMediaProviderConfirmed,
                                onMediaCapabilitySelected = onMediaCapabilitySelected,
                                mediaDiscoveryCallbacks = mediaDiscoveryCallbacks,
                                onSkipMedia = onSkipMedia,
                                onNext = onNextStep,
                                onPrevious = onPreviousStep,
                                modifier = Modifier.fillMaxSize(),
                            )
                        3 ->
                            CompletionStep(
                                isSaving = uiState.isSaving,
                                saveError = uiState.saveError,
                                onCompleteOnboarding = onCompleteOnboarding,
                                onPrevious = onPreviousStep,
                                modifier = Modifier.fillMaxSize(),
                            )
                    }
            }
        }
    }
}

@Preview(name = "OnboardingScreen — Light", showBackground = true)
@Composable
internal fun OnboardingScreenLightPreview() {
    EnclaveTheme(darkTheme = false) {
        OnboardingScreen(
            uiState = OnboardingUiState(currentStep = 0),
            onAgeConfirmedChange = {},
            onAutomaticErrorTrackingChange = {},
            onTosReviewedChange = {},
            onTosAcceptedChange = {},
            onNextStep = {},
            onPreviousStep = {},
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
            onSkipMedia = {},
            onTtsAssetFieldChange = {},
            onTtsApiKeyChanged = {},
            onTtsProviderConfirmed = {},
            ttsDiscoveryCallbacks =
                ModelDiscoveryFieldCallbacks(
                    onFetchModels = {},
                    onUpdateSearchQuery = {},
                    onToggleProviderFilter = {},
                    onClearProviderFilters = {},
                    onUpdateSortOption = {},
                ),
            onMediaAssetFieldChange = {},
            onMediaApiKeyChanged = {},
            onMediaProviderConfirmed = {},
            onMediaCapabilitySelected = {},
            mediaDiscoveryCallbacks =
                ModelDiscoveryFieldCallbacks(
                    onFetchModels = {},
                    onUpdateSearchQuery = {},
                    onToggleProviderFilter = {},
                    onClearProviderFilters = {},
                    onUpdateSortOption = {},
                ),
            onCompleteOnboarding = {},
        )
    }
}

@Preview(name = "OnboardingScreen — Dark", showBackground = true)
@Composable
internal fun OnboardingScreenDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        OnboardingScreen(
            uiState =
                OnboardingUiState(
                    currentStep = 1,
                    selectedModelChoice = ModelChoice.LOCAL,
                ),
            onAgeConfirmedChange = {},
            onAutomaticErrorTrackingChange = {},
            onTosReviewedChange = {},
            onTosAcceptedChange = {},
            onNextStep = {},
            onPreviousStep = {},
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
            onSkipMedia = {},
            onTtsAssetFieldChange = {},
            onTtsApiKeyChanged = {},
            onTtsProviderConfirmed = {},
            ttsDiscoveryCallbacks =
                ModelDiscoveryFieldCallbacks(
                    onFetchModels = {},
                    onUpdateSearchQuery = {},
                    onToggleProviderFilter = {},
                    onClearProviderFilters = {},
                    onUpdateSortOption = {},
                ),
            onMediaAssetFieldChange = {},
            onMediaApiKeyChanged = {},
            onMediaProviderConfirmed = {},
            onMediaCapabilitySelected = {},
            mediaDiscoveryCallbacks =
                ModelDiscoveryFieldCallbacks(
                    onFetchModels = {},
                    onUpdateSearchQuery = {},
                    onToggleProviderFilter = {},
                    onClearProviderFilters = {},
                    onUpdateSortOption = {},
                ),
            onCompleteOnboarding = {},
        )
    }
}
