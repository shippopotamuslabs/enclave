package com.browntowndev.enclave.feature.onboarding

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveScaffold
import com.browntowndev.enclave.feature.onboarding.steps.CompletionStep
import com.browntowndev.enclave.feature.onboarding.steps.MediaStep
import com.browntowndev.enclave.feature.onboarding.steps.MediaStepCallbacks
import com.browntowndev.enclave.feature.onboarding.steps.PlanStep
import com.browntowndev.enclave.feature.onboarding.steps.PlanStepCallbacks
import com.browntowndev.enclave.feature.onboarding.steps.PlanStepUiState
import com.browntowndev.enclave.feature.onboarding.steps.SignInStep
import com.browntowndev.enclave.feature.onboarding.steps.SignInStepCallbacks
import com.browntowndev.enclave.feature.onboarding.steps.WelcomeAgeGateStep
import com.browntowndev.enclave.feature.onboarding.steps.WelcomeStepFooter
import com.browntowndev.enclave.feature.onboarding.steps.WelcomeToggleStates

private const val FULL_ONBOARDING_STEP_COUNT = 5
private const val RESTORED_ONBOARDING_STEP_COUNT = 1

// ENC-1438 (LongParameterList, 14 params): Compose hoisting: parameters are this composable's state/callback surface; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun OnboardingScreen(
    uiState: OnboardingUiState,
    onAgeConfirmedChange: (Boolean) -> Unit,
    onAutomaticErrorTrackingChange: (Boolean) -> Unit,
    onTosReviewedChange: (Boolean) -> Unit,
    onTosAcceptedChange: (Boolean) -> Unit,
    onNextStep: () -> Unit,
    onPreviousStep: () -> Unit,
    ttsState: TtsConfigureUiState,
    mediaState: MediaConfigureUiState,
    onSignInWithGoogle: () -> Unit,
    onSubscribeClick: () -> Unit,
    onRefreshEntitlement: () -> Unit,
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
            onAgeConfirmedChange = onAgeConfirmedChange,
            onAutomaticErrorTrackingChange = onAutomaticErrorTrackingChange,
            onTosReviewedChange = onTosReviewedChange,
            onTosAcceptedChange = onTosAcceptedChange,
            onNextStep = onNextStep,
            onPreviousStep = onPreviousStep,
            onCompleteOnboarding = onCompleteOnboarding,
            onSignInWithGoogle = onSignInWithGoogle,
            onSubscribeClick = onSubscribeClick,
            onRefreshEntitlement = onRefreshEntitlement,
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
                onboardingPagerPageArgs =
                    OnboardingPagerPageArgs(
                        page = page,
                        uiState = uiState,
                        welcomeCallbacks = welcomeCallbacks,
                        ttsState = ttsState,
                        mediaState = mediaState,
                    ),
            )
        }
    }
}

// ENC-1438 (LongParameterList): OnboardingWelcomeCallbacks is itself the grouping holder for its screen/route surface; its fields are the grouped state/callback context, so grouping it further would nest a holder in a holder
@Suppress("LongParameterList")
private class OnboardingWelcomeCallbacks(
    val onAgeConfirmedChange: (Boolean) -> Unit,
    val onAutomaticErrorTrackingChange: (Boolean) -> Unit,
    val onTosReviewedChange: (Boolean) -> Unit,
    val onTosAcceptedChange: (Boolean) -> Unit,
    val onNextStep: () -> Unit,
    val onPreviousStep: () -> Unit,
    val onCompleteOnboarding: () -> Unit,
    val onSignInWithGoogle: () -> Unit,
    val onSubscribeClick: () -> Unit,
    val onRefreshEntitlement: () -> Unit,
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
    val ttsState: TtsConfigureUiState,
    val mediaState: MediaConfigureUiState,
)

@Composable
private fun OnboardingPagerPage(onboardingPagerPageArgs: OnboardingPagerPageArgs) {
    when (onboardingPagerPageArgs.uiState.flowMode) {
        OnboardingFlowModeUi.RESTORED ->
            OnboardingWelcomePage(
                uiState =
                    onboardingPagerPageArgs.uiState,
                callbacks = onboardingPagerPageArgs.welcomeCallbacks,
                restored = true,
            )
        OnboardingFlowModeUi.FULL ->
            when (onboardingPagerPageArgs.page) {
                0 ->
                    OnboardingWelcomePage(
                        uiState =
                            onboardingPagerPageArgs.uiState,
                        callbacks = onboardingPagerPageArgs.welcomeCallbacks,
                        restored = false,
                    )
                OnboardingViewModel.SIGN_IN_STEP ->
                    OnboardingSignInPage(
                        uiState = onboardingPagerPageArgs.uiState,
                        callbacks = onboardingPagerPageArgs.welcomeCallbacks,
                    )
                OnboardingViewModel.PLAN_STEP ->
                    OnboardingPlanPage(
                        uiState = onboardingPagerPageArgs.uiState,
                        callbacks = onboardingPagerPageArgs.welcomeCallbacks,
                    )
                OnboardingViewModel.MEDIA_STEP ->
                    OnboardingMediaPage(
                        uiState = onboardingPagerPageArgs.uiState,
                        welcomeCallbacks = onboardingPagerPageArgs.welcomeCallbacks,
                        ttsState = onboardingPagerPageArgs.ttsState,
                        mediaState = onboardingPagerPageArgs.mediaState,
                    )
                OnboardingViewModel.COMPLETION_STEP ->
                    OnboardingCompletionPage(
                        uiState =
                            onboardingPagerPageArgs.uiState,
                        callbacks = onboardingPagerPageArgs.welcomeCallbacks,
                    )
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
            toggles =
                WelcomeToggleStates(
                    ageConfirmed = uiState.ageConfirmed,
                    onAgeConfirmedChange = callbacks.onAgeConfirmedChange,
                    automaticErrorTrackingEnabled = uiState.automaticErrorTrackingEnabled,
                    onAutomaticErrorTrackingChange = callbacks.onAutomaticErrorTrackingChange,
                    tosReviewed = uiState.tosReviewed,
                    onTosReviewedChange = callbacks.onTosReviewedChange,
                    tosAccepted = uiState.tosAccepted,
                    onTosAcceptedChange = callbacks.onTosAcceptedChange,
                ),
            footer =
                WelcomeStepFooter(
                    onNext = callbacks.onNextStep,
                    isSaving = uiState.isSaving,
                    saveError = uiState.saveError,
                    continueButtonText = "GET STARTED",
                ),
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        WelcomeAgeGateStep(
            toggles =
                WelcomeToggleStates(
                    ageConfirmed = uiState.ageConfirmed,
                    onAgeConfirmedChange = callbacks.onAgeConfirmedChange,
                    automaticErrorTrackingEnabled = uiState.automaticErrorTrackingEnabled,
                    onAutomaticErrorTrackingChange = callbacks.onAutomaticErrorTrackingChange,
                    tosReviewed = uiState.tosReviewed,
                    onTosReviewedChange = callbacks.onTosReviewedChange,
                    tosAccepted = uiState.tosAccepted,
                    onTosAcceptedChange = callbacks.onTosAcceptedChange,
                ),
            footer =
                WelcomeStepFooter(
                    onNext = callbacks.onNextStep,
                ),
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun OnboardingSignInPage(
    uiState: OnboardingUiState,
    callbacks: OnboardingWelcomeCallbacks,
) {
    SignInStep(
        signInState = uiState.signInState,
        signInError = uiState.signInError,
        callbacks =
            SignInStepCallbacks(
                onSignInClick = callbacks.onSignInWithGoogle,
                onNext = callbacks.onNextStep,
                onPrevious = callbacks.onPreviousStep,
            ),
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun OnboardingPlanPage(
    uiState: OnboardingUiState,
    callbacks: OnboardingWelcomeCallbacks,
) {
    val planStepState =
        PlanStepUiState(
            planState = uiState.planState,
            isRefreshingPlan = uiState.isRefreshingPlan,
            isStartingCheckout = uiState.isStartingCheckout,
            checkoutErrorMessage = uiState.checkoutErrorMessage,
        )
    PlanStep(
        state = planStepState,
        callbacks =
            PlanStepCallbacks(
                onSubscribeClick = callbacks.onSubscribeClick,
                onRefreshClick = callbacks.onRefreshEntitlement,
                onNext = callbacks.onNextStep,
                onPrevious = callbacks.onPreviousStep,
            ),
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun OnboardingMediaPage(
    uiState: OnboardingUiState,
    welcomeCallbacks: OnboardingWelcomeCallbacks,
    ttsState: TtsConfigureUiState,
    mediaState: MediaConfigureUiState,
) {
    MediaStep(
        isTtsConfigured = uiState.isTtsConfigured,
        ttsState = ttsState,
        mediaState = mediaState,
        callbacks =
            MediaStepCallbacks(
                onNext = welcomeCallbacks.onNextStep,
                onPrevious = welcomeCallbacks.onPreviousStep,
                onSkip = welcomeCallbacks.onNextStep,
            ),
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
