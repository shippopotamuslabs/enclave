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
    // ENC-1376 D1: restore the open-time snapshot on Back (the snapshot
    // itself is taken inside onCapabilitySelected, before it mutates).
    val onConfigureBack: () -> Unit,
    val discoveryCallbacks: ModelDiscoveryFieldCallbacks,
) {
    companion object {
        /**
         * No-op instance for previews and screenshot samples, so adding a
         * media callback touches this one definition instead of every
         * preview. Production wiring (OnboardingRoute) never uses it.
         */
        val PREVIEW =
            MediaConfigureCallbacks(
                onAssetChange = {},
                onApiKeyChange = {},
                onConfirm = {},
                onCapabilitySelected = {},
                onConfigureBack = {},
                discoveryCallbacks =
                    ModelDiscoveryFieldCallbacks(
                        onFetchModels = {},
                        onUpdateSearchQuery = {},
                        onToggleProviderFilter = {},
                        onClearProviderFilters = {},
                        onUpdateSortOption = {},
                    ),
            )
    }
}
