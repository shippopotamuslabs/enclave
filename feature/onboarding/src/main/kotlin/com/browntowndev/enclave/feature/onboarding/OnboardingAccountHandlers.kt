package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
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
        EntitlementState.Checking,
        EntitlementState.Error,
        -> OnboardingPlanUi.UNKNOWN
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
                    val signedIn =
                        state.copy(
                            signInState = OnboardingSignInUi.SIGNED_IN,
                            signInError = null,
                        )
                    // Guard: only auto-advance when the user is still on the
                    // sign-in step; a step change mid-flight wins.
                    if (state.currentStep == OnboardingViewModel.SIGN_IN_STEP) {
                        advanceOnboardingFromSignInStep(signedIn)
                    } else {
                        signedIn
                    }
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
            errorHandler.handleOnboardingFailure(
                operationName = "onboarding.signin.google",
                userMessage = "",
                cause = e,
                devMessage = "onboarding_signin_google_failed",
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

fun OnboardingViewModel.onContinueWithoutAccount() {
    if (uiState.value.signInState == OnboardingSignInUi.SIGNING_IN) return
    vmScope.launch {
        try {
            recordAccountPresenceChoiceUseCase(AccountPresenceChoice.NoAccount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorHandler.handleOnboardingFailure(
                operationName = "onboarding.continueWithoutAccount",
                userMessage = "",
                cause = e,
                devMessage = "onboarding_continue_without_account_failed",
            )
            mutableUiStateFlow().update { state ->
                state.copy(signInError = "Could not save your choice. Please try again.")
            }
            return@launch
        }
        mutableUiStateFlow().update { state ->
            if (state.currentStep == OnboardingViewModel.SIGN_IN_STEP) {
                state.copy(currentStep = OnboardingViewModel.COMPLETION_STEP)
            } else {
                state
            }
        }
    }
}

/**
 * Owns the reactive Enclave Cloud plan reading for the plan step (ENC-588).
 * Collects the entitlement StateFlow inside the ViewModel scope and writes
 * UiState directly (mirroring OnboardingMediaCoordinator), so UiState
 * planState is the single source every decision reads.
 */
internal class OnboardingAccountCoordinator(
    scope: CoroutineScope,
    uiState: MutableStateFlow<OnboardingUiState>,
    observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
) {
    init {
        observeEntitlementStateUseCase()
            .onEach { entitlement ->
                uiState.update { state -> state.withEntitlement(entitlement.toPlanUi()) }
            }.launchIn(scope)
    }
}

/**
 * Upper bound for the plan refresh spinner. Triggering a manual refresh calls
 * `retryEntitlementCheckUseCase()`; the spinner clears on the next entitlement
 * emission, or when this timeout elapses with none.
 */
internal const val PLAN_REFRESH_TIMEOUT_MILLIS = 3_000L

/**
 * Manual plan refresh for webhook lag: re-runs `checkEntitlement` and shows
 * Checking until the next entitlement emission (or timeout).
 *
 * Each tap takes a new generation token and cancels the prior tap's timeout
 * job. An emission clears the spinner without cancelling the pending
 * timeout, so the token check is what stops that stale timeout from
 * clearing a later tap's spinner when it fires.
 */
fun OnboardingViewModel.onRefreshEntitlement() {
    if (uiState.value.isRefreshingPlan) return
    planRefreshTimeoutJob?.cancel()
    val generation = ++planRefreshGeneration
    mutableUiStateFlow().update { it.copy(isRefreshingPlan = true) }
    retryEntitlementCheckUseCase()
    planRefreshTimeoutJob =
        vmScope.launch {
            delay(PLAN_REFRESH_TIMEOUT_MILLIS)
            mutableUiStateFlow().update { state ->
                if (state.isRefreshingPlan && planRefreshGeneration == generation) {
                    state.copy(isRefreshingPlan = false)
                } else {
                    state
                }
            }
        }
}
