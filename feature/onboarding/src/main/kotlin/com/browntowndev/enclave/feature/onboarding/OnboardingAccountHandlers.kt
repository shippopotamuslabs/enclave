package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Enclave Cloud subscribe web hop (ENC-588). The existing web page stays the
 * checkout entry point; the reactive entitlement listener plus the manual
 * refresh on the plan step cover webhook lag after the browser returns.
 */
internal const val ONBOARDING_SUBSCRIBE_URL = "https://shippopotamuslabs.com/enclave/subscribe"

/** Maps the domain entitlement onto the plan step's presentation state. */
internal fun EntitlementState.toPlanUi(): OnboardingPlanUi =
    when (this) {
        is EntitlementState.Entitled -> OnboardingPlanUi.ENTITLED
        EntitlementState.NotEntitled -> OnboardingPlanUi.NOT_ENTITLED
        EntitlementState.SignedOut -> OnboardingPlanUi.SIGNED_OUT
        EntitlementState.Unknown -> OnboardingPlanUi.UNKNOWN
    }

/**
 * Applies an entitlement reading to the plan step. A signed-in reading also
 * marks the sign-in step signed in; a signed-out reading clears it unless a
 * sign-in attempt is currently running.
 */
internal fun OnboardingUiState.withEntitlement(plan: OnboardingPlanUi): OnboardingUiState {
    val nextSignInState =
        when (plan) {
            OnboardingPlanUi.ENTITLED, OnboardingPlanUi.NOT_ENTITLED -> OnboardingSignInUi.SIGNED_IN
            OnboardingPlanUi.SIGNED_OUT ->
                if (signInState == OnboardingSignInUi.SIGNING_IN) {
                    signInState
                } else {
                    OnboardingSignInUi.SIGNED_OUT
                }
            OnboardingPlanUi.UNKNOWN -> signInState
        }
    return copy(
        planState = plan,
        signInState = nextSignInState,
        isRefreshingPlan = false,
    )
}

fun OnboardingViewModel.onSignInWithGoogle() {
    if (uiState.value.signInState == OnboardingSignInUi.SIGNING_IN) return
    mutableUiStateFlow().update { it.copy(signInState = OnboardingSignInUi.SIGNING_IN, signInError = null) }
    vmScope.launch {
        try {
            val result = loginWithGoogleUseCase()
            if (result.isSuccess) {
                mutableUiStateFlow().update { state ->
                    state
                        .withEntitlement(observeEntitlementStateUseCase().value.toPlanUi())
                        .copy(
                            signInState = OnboardingSignInUi.SIGNED_IN,
                            signInError = null,
                            currentStep = OnboardingViewModel.PLAN_STEP,
                        )
                }
            } else {
                mutableUiStateFlow().update { state ->
                    state.copy(
                        signInState = OnboardingSignInUi.SIGNED_OUT,
                        signInError = result.exceptionOrNull()?.message ?: "Sign-in failed. Please try again.",
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorHandler.handleExpected(
                operationName = "onboarding.signin.google",
                userMessage = "",
                cause = e,
            )
            mutableUiStateFlow().update { state ->
                state.copy(
                    signInState = OnboardingSignInUi.SIGNED_OUT,
                    signInError = "Sign-in failed. Please try again.",
                )
            }
        }
    }
}

/**
 * Owns the reactive Enclave Cloud plan reading for the plan step (ENC-588).
 * Kept out of the ViewModel body so the ViewModel keeps a single public
 * StateFlow (its UiState); the route forwards each reading into UiState.
 */
internal class OnboardingAccountCoordinator(
    scope: CoroutineScope,
    observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
) {
    val entitlementPlanUi: StateFlow<OnboardingPlanUi> =
        observeEntitlementStateUseCase()
            .map { entitlement -> entitlement.toPlanUi() }
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), OnboardingPlanUi.UNKNOWN)
}

/** Forwards a reactive entitlement reading into the plan step state. */
fun OnboardingViewModel.onPlanUiObserved(plan: OnboardingPlanUi) {
    mutableUiStateFlow().update { state -> state.withEntitlement(plan) }
}

/** Manual plan refresh for webhook lag: re-reads the reactive entitlement value. */
fun OnboardingViewModel.onRefreshEntitlement() {
    mutableUiStateFlow().update { it.copy(isRefreshingPlan = true) }
    mutableUiStateFlow().update { state ->
        state.withEntitlement(observeEntitlementStateUseCase().value.toPlanUi())
    }
}
