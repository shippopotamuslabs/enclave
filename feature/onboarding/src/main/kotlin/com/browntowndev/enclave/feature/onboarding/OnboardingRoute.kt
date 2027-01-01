package com.browntowndev.enclave.feature.onboarding

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException


@Composable
fun OnboardingRoute(
    onOnboardingComplete: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    OnboardingEventsEffect(viewModel = viewModel, onOnboardingComplete = onOnboardingComplete)
    val mediaCallbacks = rememberMediaCallbacks(viewModel)
    val ttsDiscoveryCallbacks = rememberTtsDiscoveryCallbacks(viewModel)
    val ttsCallbacks = rememberTtsCallbacks(viewModel = viewModel, ttsDiscoveryCallbacks = ttsDiscoveryCallbacks)
    val ttsState = onboardingTtsState(uiState = uiState, callbacks = ttsCallbacks)
    val mediaState = onboardingMediaState(uiState = uiState, callbacks = mediaCallbacks)
    OnboardingCheckoutResumeEffect(viewModel = viewModel)
    OnboardingCheckoutUrlEffect(viewModel = viewModel)
    val onSubscribeClick = remember(viewModel) { viewModel::onSubscribeClick }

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
private fun OnboardingCheckoutResumeEffect(viewModel: OnboardingViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    viewModel.onResume()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun OnboardingCheckoutUrlEffect(viewModel: OnboardingViewModel) {
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.checkoutUrlEvents.collect { url ->
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                viewModel.onCheckoutOpenFailed()
            }
        }
    }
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
            onConfigureBack = viewModel.mediaCoordinator::restoreMediaConfigureSnapshot,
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
            onConfigureOpened = viewModel::onTtsConfigureOpened,
            onConfigureBack = viewModel::onTtsConfigureBack,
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
        isConfigured = uiState.isTtsConfigured,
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
