package com.browntowndev.enclave.feature.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle


@Composable
fun OnboardingRoute(
    onOnboardingComplete: (ModelChoice, Set<String>) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is OnboardingEvent.NavigateToChat -> onOnboardingComplete(event.modelChoice, event.apiSlots.map { it.name }.toSet())
            }
        }
    }

    val discoveryCallbacks =
        remember(viewModel) {
            ModelDiscoveryFieldCallbacks(
                onFetchModels = viewModel::onDiscoverModels,
                onUpdateSearchQuery = viewModel::onUpdateModelSearchQuery,
                onToggleProviderFilter = viewModel::onToggleModelProviderFilter,
                onClearProviderFilters = viewModel::onClearModelProviderFilters,
                onUpdateSortOption = viewModel::onUpdateModelSortOption,
            )
        }

    OnboardingScreen(
        uiState = uiState,
        onAgeConfirmedChange = viewModel::onAgeConfirmedChange,
        onAutomaticErrorTrackingChange = viewModel::onAutomaticErrorTrackingChange,
        onTosReviewedChange = viewModel::onTosReviewedChange,
        onTosAcceptedChange = viewModel::onTosAcceptedChange,
        onNextStep = viewModel::onNextStep,
        onPreviousStep = viewModel::onPreviousStep,
        onModelChoiceSelected = viewModel::onModelChoiceSelected,
        onProviderSelected = viewModel::onProviderSelected,
        onApiKeyChanged = viewModel::onApiKeyChanged,
        onApiModelAssetFieldChange = viewModel::onApiModelAssetFieldChange,
        onApiModelConfigFieldChange = viewModel::onApiModelConfigFieldChange,
        onTestApiProviderConnection = viewModel::onTestApiProviderConnection,
        discoveryCallbacks = discoveryCallbacks,
        onShowOpenRouterProvidersSheet = viewModel::onShowOpenRouterProvidersSheet,
        onSkipMedia = viewModel::onSkipMedia,
        onSaveTtsProvider = viewModel::onSaveTtsProvider,
        onSaveMediaProvider = viewModel::onSaveMediaProvider,
        onCompleteOnboarding = viewModel::onCompleteOnboarding,
        modifier = modifier,
    )
}
