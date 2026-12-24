package com.browntowndev.enclave.feature.onboarding

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle


@Composable
fun OnboardingRoute(
    onOnboardingComplete: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val entitlementPlanUi by viewModel.accountCoordinator.entitlementPlanUi.collectAsStateWithLifecycle()
    LaunchedEffect(entitlementPlanUi) {
        viewModel.onPlanUiObserved(entitlementPlanUi)
    }

    OnboardingEventsEffect(viewModel = viewModel, onOnboardingComplete = onOnboardingComplete)
    val mediaCallbacks = rememberMediaCallbacks(viewModel)
    val ttsDiscoveryCallbacks = rememberTtsDiscoveryCallbacks(viewModel)
    val ttsCallbacks = rememberTtsCallbacks(viewModel = viewModel, ttsDiscoveryCallbacks = ttsDiscoveryCallbacks)
    val ttsState = onboardingTtsState(uiState = uiState, callbacks = ttsCallbacks)
    val mediaState = onboardingMediaState(uiState = uiState, callbacks = mediaCallbacks)
    val context = LocalContext.current
    val onSubscribeClick = remember(context) {
        {
            context.startActivity(Intent(Intent.ACTION_VIEW, ONBOARDING_SUBSCRIBE_URL.toUri()))
        }
    }

    OnboardingScreen(
        uiState = uiState,
        onAgeConfirmedChange = viewModel::onAgeConfirmedChange,
        onAutomaticErrorTrackingChange = viewModel::onAutomaticErrorTrackingChange,
        onTosReviewedChange = viewModel::onTosReviewedChange,
        onTosAcceptedChange = viewModel::onTosAcceptedChange,
        onNextStep = viewModel::onNextStep,
        onPreviousStep = viewModel::onPreviousStep,
        ttsState = ttsState,
        mediaState = mediaState,
        onSignInWithGoogle = viewModel::onSignInWithGoogle,
        onSubscribeClick = onSubscribeClick,
        onRefreshEntitlement = viewModel::onRefreshEntitlement,
        onCompleteOnboarding = viewModel::onCompleteOnboarding,
        modifier = modifier,
    )
}

@Composable
private fun OnboardingEventsEffect(
    viewModel: OnboardingViewModel,
    onOnboardingComplete: () -> Unit,
) {
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is OnboardingEvent.NavigateToChat -> onOnboardingComplete()
            }
        }
    }
}

@Composable
private fun rememberMediaCallbacks(viewModel: OnboardingViewModel): MediaConfigureCallbacks =
    remember(viewModel) {
        MediaConfigureCallbacks(
            onAssetChange = viewModel.mediaCoordinator::onMediaAssetFieldChange,
            onApiKeyChange = viewModel.mediaCoordinator::onMediaApiKeyChanged,
            onConfirm = viewModel.mediaCoordinator::onMediaProviderConfirmed,
            onCapabilitySelected = viewModel.mediaCoordinator::onMediaCapabilitySelected,
            discoveryCallbacks =
                ModelDiscoveryFieldCallbacks(
                    onFetchModels = viewModel.mediaCoordinator::onFetchMediaModels,
                    onUpdateSearchQuery = viewModel.mediaCoordinator::onUpdateMediaModelSearchQuery,
                    onToggleProviderFilter = viewModel.mediaCoordinator::onToggleMediaModelProviderFilter,
                    onClearProviderFilters = viewModel.mediaCoordinator::onClearMediaModelProviderFilters,
                    onUpdateSortOption = viewModel.mediaCoordinator::onUpdateMediaModelSortOption,
                ),
        )
    }

@Composable
private fun rememberTtsDiscoveryCallbacks(viewModel: OnboardingViewModel): ModelDiscoveryFieldCallbacks =
    remember(viewModel) {
        ModelDiscoveryFieldCallbacks(
            onFetchModels = viewModel::onFetchTtsModels,
            onUpdateSearchQuery = viewModel::onUpdateTtsModelSearchQuery,
            onToggleProviderFilter = viewModel::onToggleTtsModelProviderFilter,
            onClearProviderFilters = viewModel::onClearTtsModelProviderFilters,
            onUpdateSortOption = viewModel::onUpdateTtsModelSortOption,
        )
    }

@Composable
private fun rememberTtsCallbacks(
    viewModel: OnboardingViewModel,
    ttsDiscoveryCallbacks: ModelDiscoveryFieldCallbacks,
): TtsConfigureCallbacks =
    remember(viewModel) {
        TtsConfigureCallbacks(
            onAssetChange = viewModel::onTtsAssetFieldChange,
            onApiKeyChange = viewModel::onTtsApiKeyChanged,
            onConfirm = viewModel::onTtsProviderConfirmed,
            discoveryCallbacks = ttsDiscoveryCallbacks,
        )
    }

private fun onboardingTtsState(
    uiState: OnboardingUiState,
    callbacks: TtsConfigureCallbacks,
): TtsConfigureUiState =
    TtsConfigureUiState(
        draft = uiState.ttsProviderAssetDraft,
        discovery = uiState.ttsDiscovery,
        apiKey = uiState.ttsApiKey,
        discoveryError = uiState.ttsDiscoveryError,
        callbacks = callbacks,
    )

private fun onboardingMediaState(
    uiState: OnboardingUiState,
    callbacks: MediaConfigureCallbacks,
): MediaConfigureUiState =
    MediaConfigureUiState(
        draft = uiState.mediaProviderAssetDraft,
        discovery = uiState.mediaDiscovery,
        apiKey = uiState.mediaApiKey,
        discoveryError = uiState.mediaDiscoveryError,
        isConfigured = uiState.isMediaConfigured,
        callbacks = callbacks,
    )
