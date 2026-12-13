package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState

data class OnboardingUiState(
    val flowMode: OnboardingFlowModeUi = OnboardingFlowModeUi.FULL,
    val currentStep: Int = 0,
    val ageConfirmed: Boolean = false,
    val automaticErrorTrackingEnabled: Boolean = false,
    val tosReviewed: Boolean = false,
    val tosAccepted: Boolean = false,
    val selectedModelChoice: ModelChoice = ModelChoice.UNDECIDED,
    val selectedProvider: ApiProviderUi? = null,
    val apiModelAssetDraft: ApiModelAssetUi =
        ApiModelAssetUi(
            credentialsId = "",
            displayName = "",
            provider = ApiProviderUi.ANTHROPIC,
            baseUrl = null,
            credentialAlias = "",
            configurations = emptyList(),
        ),
    val apiModelPresetDraft: ApiModelConfigUi = ApiModelConfigUi(),
    val apiModelDiscovery: ApiModelDiscoveryUiState = ApiModelDiscoveryUiState(),
    val apiModelParameterSupport: ApiModelParameterSupportUi = ApiModelParameterSupportUi.DEFAULT,
    val connectionTestStatus: ApiConnectionTestStatus = ApiConnectionTestStatus.IDLE,
    val openRouterEndpointsState: OpenRouterEndpointsUiState = OpenRouterEndpointsUiState(),
    val isOpenRouterProvidersSheetOpen: Boolean = false,
    val apiKey: String = "",
    val discoveryError: String? = null,
    val isSaving: Boolean = false,
    val saveError: String? = null,
    val ttsProviderAssetDraft: TtsProviderAssetUi =
        TtsProviderAssetUi(provider = ApiProviderUi.XAI),
    val ttsDiscovery: ApiModelDiscoveryUiState = ApiModelDiscoveryUiState(),
    val ttsDiscoveryError: String? = null,
    val ttsApiKey: String = "",
    val mediaProviderAssetDraft: MediaProviderAssetUi = MediaProviderAssetUi(),
    val mediaDiscovery: ApiModelDiscoveryUiState = ApiModelDiscoveryUiState(),
    val mediaDiscoveryError: String? = null,
    val mediaApiKey: String = "",
    val isTtsConfigured: Boolean = false,
    val isMediaConfigured: Boolean = false,
)

enum class ModelChoice {
    UNDECIDED,
    LOCAL,
    API,

    /** Existing account with synced model configuration; skip setup steps. */
    RESTORED,
}
