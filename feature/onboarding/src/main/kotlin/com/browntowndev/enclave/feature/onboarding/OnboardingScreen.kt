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
    ttsState: TtsConfigureUiState,
    mediaState: MediaConfigureUiState,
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

    val welcomeCallbacks =
        OnboardingWelcomeCallbacks(
            onAgeConfirmedChange = onAgeConfirmedChange, onAutomaticErrorTrackingChange = onAutomaticErrorTrackingChange,
            onTosReviewedChange = onTosReviewedChange, onTosAcceptedChange = onTosAcceptedChange,
            onNextStep = onNextStep, onPreviousStep = onPreviousStep,
            onCompleteOnboarding = onCompleteOnboarding,
        )
    val modelCallbacks =
        OnboardingModelCallbacks(
            onModelChoiceSelected = onModelChoiceSelected, onProviderSelected = onProviderSelected,
            onApiKeyChanged = onApiKeyChanged, onApiModelAssetFieldChange = onApiModelAssetFieldChange,
            onApiModelConfigFieldChange = onApiModelConfigFieldChange,
            onTestApiProviderConnection = onTestApiProviderConnection,
            discoveryCallbacks = discoveryCallbacks, onShowOpenRouterProvidersSheet = onShowOpenRouterProvidersSheet,
        )
    // Sync pager to ViewModel currentStep
    OnboardingPagerSyncEffect(pagerState = pagerState, currentStep = uiState.currentStep)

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
            OnboardingPagerPage(
                onboardingPagerPageArgs = OnboardingPagerPageArgs(
                    page = page,
                    uiState = uiState,
                    welcomeCallbacks = welcomeCallbacks,
                    modelCallbacks = modelCallbacks,
                    ttsState = ttsState,
                    mediaState = mediaState,
                    onSkipMedia = onSkipMedia,
                ),
            )
        }
    }
}

private class OnboardingWelcomeCallbacks(
    val onAgeConfirmedChange: (Boolean) -> Unit,
    val onAutomaticErrorTrackingChange: (Boolean) -> Unit,
    val onTosReviewedChange: (Boolean) -> Unit,
    val onTosAcceptedChange: (Boolean) -> Unit,
    val onNextStep: () -> Unit,
    val onPreviousStep: () -> Unit,
    val onCompleteOnboarding: () -> Unit,
)

private class OnboardingModelCallbacks(
    val onModelChoiceSelected: (ModelChoice) -> Unit,
    val onProviderSelected: (ApiProviderUi) -> Unit,
    val onApiKeyChanged: (String) -> Unit,
    val onApiModelAssetFieldChange: (ApiModelAssetUi) -> Unit,
    val onApiModelConfigFieldChange: (ApiModelConfigUi) -> Unit,
    val onTestApiProviderConnection: () -> Unit,
    val discoveryCallbacks: ModelDiscoveryFieldCallbacks,
    val onShowOpenRouterProvidersSheet: (Boolean) -> Unit,
)

@Composable
private fun OnboardingPagerSyncEffect(
    pagerState: androidx.compose.foundation.pager.PagerState,
    currentStep: Int,
) {
    LaunchedEffect(currentStep) {
        if (pagerState.currentPage != currentStep) {
            pagerState.animateScrollToPage(currentStep)
        }
    }
}

private data class OnboardingPagerPageArgs(
    val page: Int,
    val uiState: OnboardingUiState,
    val welcomeCallbacks: OnboardingWelcomeCallbacks,
    val modelCallbacks: OnboardingModelCallbacks,
    val ttsState: TtsConfigureUiState,
    val mediaState: MediaConfigureUiState,
    val onSkipMedia: () -> Unit,
)

@Composable
private fun OnboardingPagerPage(
    onboardingPagerPageArgs: OnboardingPagerPageArgs,
) {
    when (onboardingPagerPageArgs.uiState.flowMode) {
        OnboardingFlowModeUi.RESTORED ->
            OnboardingWelcomePage(uiState =
                onboardingPagerPageArgs.uiState, callbacks = onboardingPagerPageArgs.welcomeCallbacks, restored = true)
        OnboardingFlowModeUi.FULL ->
            when (onboardingPagerPageArgs.page) {
                0 -> OnboardingWelcomePage(uiState =
                    onboardingPagerPageArgs.uiState, callbacks = onboardingPagerPageArgs.welcomeCallbacks, restored = false)
                1 ->
                    OnboardingModelChoicePage(
                        uiState = onboardingPagerPageArgs.uiState,
                        callbacks = onboardingPagerPageArgs.modelCallbacks,
                        welcomeCallbacks = onboardingPagerPageArgs.welcomeCallbacks,
                    )
                2 ->
                    OnboardingMediaPage(
                        uiState = onboardingPagerPageArgs.uiState,
                        welcomeCallbacks = onboardingPagerPageArgs.welcomeCallbacks,
                        ttsState = onboardingPagerPageArgs.ttsState,
                        mediaState = onboardingPagerPageArgs.mediaState,
                        onSkipMedia = onboardingPagerPageArgs.onSkipMedia,
                    )
                3 -> OnboardingCompletionPage(uiState =
                    onboardingPagerPageArgs.uiState, callbacks = onboardingPagerPageArgs.welcomeCallbacks)
            }
    }
}

@Composable
private fun OnboardingWelcomePage(
    uiState: OnboardingUiState,
    callbacks: OnboardingWelcomeCallbacks,
    restored: Boolean,
) {
    if (restored) {
        WelcomeAgeGateStep(
            ageConfirmed = uiState.ageConfirmed,
            onAgeConfirmedChange = callbacks.onAgeConfirmedChange,
            automaticErrorTrackingEnabled = uiState.automaticErrorTrackingEnabled,
            onAutomaticErrorTrackingChange = callbacks.onAutomaticErrorTrackingChange,
            tosReviewed = uiState.tosReviewed,
            onTosReviewedChange = callbacks.onTosReviewedChange,
            tosAccepted = uiState.tosAccepted,
            onTosAcceptedChange = callbacks.onTosAcceptedChange,
            onNext = callbacks.onNextStep,
            isSaving = uiState.isSaving,
            saveError = uiState.saveError,
            continueButtonText = "GET STARTED",
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        WelcomeAgeGateStep(
            ageConfirmed = uiState.ageConfirmed,
            onAgeConfirmedChange = callbacks.onAgeConfirmedChange,
            automaticErrorTrackingEnabled = uiState.automaticErrorTrackingEnabled,
            onAutomaticErrorTrackingChange = callbacks.onAutomaticErrorTrackingChange,
            tosReviewed = uiState.tosReviewed,
            onTosReviewedChange = callbacks.onTosReviewedChange,
            tosAccepted = uiState.tosAccepted,
            onTosAcceptedChange = callbacks.onTosAcceptedChange,
            onNext = callbacks.onNextStep,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun OnboardingModelChoicePage(
    uiState: OnboardingUiState,
    callbacks: OnboardingModelCallbacks,
    welcomeCallbacks: OnboardingWelcomeCallbacks,
) {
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
        onModelChoiceSelected = callbacks.onModelChoiceSelected,
        onProviderSelected = callbacks.onProviderSelected,
        onApiKeyChanged = callbacks.onApiKeyChanged,
        onApiModelAssetFieldChange = callbacks.onApiModelAssetFieldChange,
        onApiModelConfigFieldChange = callbacks.onApiModelConfigFieldChange,
        onTestApiProviderConnection = callbacks.onTestApiProviderConnection,
        discoveryCallbacks = callbacks.discoveryCallbacks,
        onShowOpenRouterProvidersSheet = callbacks.onShowOpenRouterProvidersSheet,
        onNext = welcomeCallbacks.onNextStep,
        onPrevious = welcomeCallbacks.onPreviousStep,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun OnboardingMediaPage(
    uiState: OnboardingUiState,
    welcomeCallbacks: OnboardingWelcomeCallbacks,
    ttsState: TtsConfigureUiState,
    mediaState: MediaConfigureUiState,
    onSkipMedia: () -> Unit,
) {
    MediaStep(
        isTtsConfigured = uiState.isTtsConfigured,
        ttsState = ttsState,
        mediaState = mediaState,
        onSkipMedia = onSkipMedia,
        onNext = welcomeCallbacks.onNextStep,
        onPrevious = welcomeCallbacks.onPreviousStep,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun OnboardingCompletionPage(
    uiState: OnboardingUiState,
    callbacks: OnboardingWelcomeCallbacks,
) {
    CompletionStep(
        isSaving = uiState.isSaving,
        saveError = uiState.saveError,
        onCompleteOnboarding = callbacks.onCompleteOnboarding,
        onPrevious = callbacks.onPreviousStep,
        modifier = Modifier.fillMaxSize(),
    )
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
            ttsState = TtsConfigureUiState(callbacks = TtsConfigureCallbacks.PREVIEW),
            mediaState =
                MediaConfigureUiState(
                    callbacks = MediaConfigureCallbacks.PREVIEW,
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
            ttsState = TtsConfigureUiState(callbacks = TtsConfigureCallbacks.PREVIEW),
            mediaState =
                MediaConfigureUiState(
                    callbacks = MediaConfigureCallbacks.PREVIEW,
                ),
            onCompleteOnboarding = {},
        )
    }
}
