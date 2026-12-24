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
    val hasSelectedProvider: Boolean = false,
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
    val signInState: OnboardingSignInUi = OnboardingSignInUi.SIGNED_OUT,
    val signInError: String? = null,
    val planState: OnboardingPlanUi = OnboardingPlanUi.UNKNOWN,
    val isRefreshingPlan: Boolean = false,
) {
    /**
     * The selected provider, derived from the single source of truth
     * ([apiModelAssetDraft]'s provider, gated by [hasSelectedProvider]) so the
     * two can never disagree. Null until the user picks a provider.
     */
    val selectedProvider: ApiProviderUi?
        get() = if (hasSelectedProvider) apiModelAssetDraft.provider else null
}

/** Presentation mirror of the onboarding sign-in step state (ENC-588). */
enum class OnboardingSignInUi {
    SIGNED_OUT,
    SIGNING_IN,
    SIGNED_IN,
}

/** Presentation mirror of the Enclave Cloud plan step state (ENC-588). */
enum class OnboardingPlanUi {
    SIGNED_OUT,
    NOT_ENTITLED,
    ENTITLED,
    UNKNOWN,
}

enum class ModelChoice {
    UNDECIDED,
    LOCAL,
    API,

    /**
     * Optional model setup skipped in onboarding (ENC-860). Completion records the
     * not-chosen decision for every optional pack and routes straight into the app;
     * the model is chosen later in Settings or from a feature's configure state.
     */
    SET_UP_LATER,

    /** Existing account with synced model configuration; skip setup steps. */
    RESTORED,
}
