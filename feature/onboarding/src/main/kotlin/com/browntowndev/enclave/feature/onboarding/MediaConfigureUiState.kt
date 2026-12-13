package com.browntowndev.enclave.feature.onboarding

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks

/**
 * Media configure state + callbacks as one holder, constructed once in
 * [OnboardingRoute] and threaded as a single parameter through
 * [OnboardingScreen] -> MediaStep -> MediaConfigureStep, instead of passing
 * every media field individually through four layers.
 */
@Immutable
data class MediaConfigureUiState(
    val draft: MediaProviderAssetUi = MediaProviderAssetUi(),
    val discovery: ApiModelDiscoveryUiState = ApiModelDiscoveryUiState(),
    val apiKey: String = "",
    val discoveryError: String? = null,
    val isConfigured: Boolean = false,
    val callbacks: MediaConfigureCallbacks,
)

@Immutable
data class MediaConfigureCallbacks(
    val onAssetChange: (MediaProviderAssetUi) -> Unit,
    val onApiKeyChange: (String) -> Unit,
    val onConfirm: () -> Unit,
    val onCapabilitySelected: (MediaCapabilityUi) -> Unit,
    val discoveryCallbacks: ModelDiscoveryFieldCallbacks,
)
