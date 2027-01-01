package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState

data class OnboardingUiState(
    val flowMode: OnboardingFlowModeUi = OnboardingFlowModeUi.FULL,
    val currentStep: Int = 0,
    // False until the first flow-mode resolution lands (ENC-1452): while
    // the resolver is still suspended on the entitlement verdict, the
    // default FULL mode must not let the user leave the welcome step,
    // or the freeze would forfeit a RESTORED seating.
    val isFlowModeResolved: Boolean = false,
    val ageConfirmed: Boolean = false,
    val automaticErrorTrackingEnabled: Boolean = false,
    val tosReviewed: Boolean = false,
    val tosAccepted: Boolean = false,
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
    val isStartingCheckout: Boolean = false,
    val checkoutErrorMessage: String? = null,
)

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
    ERROR,
}
