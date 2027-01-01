package com.browntowndev.enclave.feature.onboarding

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks

/**
 * TTS configure state + callbacks as one holder, constructed once in
 * [OnboardingRoute] and threaded as a single parameter through
 * [OnboardingScreen] -> MediaStep -> TtsConfigureStep, instead of passing
 * every TTS field individually through four layers. Mirrors
 * [MediaConfigureUiState] / [MediaConfigureCallbacks].
 */
@Immutable
data class TtsConfigureUiState(
    val draft: TtsProviderAssetUi = TtsProviderAssetUi(),
    val discovery: ApiModelDiscoveryUiState = ApiModelDiscoveryUiState(),
    val apiKey: String = "",
    val discoveryError: String? = null,
    // ENC-1376 D6: the confirmed flag rides the holder (mirrors
    // MediaConfigureUiState.isConfigured) so MediaStep reads one state.
    val isConfigured: Boolean = false,
    val callbacks: TtsConfigureCallbacks,
)

@Immutable
data class TtsConfigureCallbacks(
    val onAssetChange: (TtsProviderAssetUi) -> Unit,
    val onApiKeyChange: (String) -> Unit,
    val onConfirm: () -> Unit,
    // ENC-1376 D1: snapshot on open / restore on Back, so peeking at the
    // TTS pane cannot destroy a confirmed override.
    val onConfigureOpened: () -> Unit,
    val onConfigureBack: () -> Unit,
    val discoveryCallbacks: ModelDiscoveryFieldCallbacks,
) {
    companion object {
        /**
         * No-op instance for previews and screenshot samples, mirroring
         * [MediaConfigureCallbacks.PREVIEW]. Production wiring
         * (OnboardingRoute) never uses it.
         */
        val PREVIEW =
            TtsConfigureCallbacks(
                onAssetChange = {},
                onApiKeyChange = {},
                onConfirm = {},
                onConfigureOpened = {},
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
