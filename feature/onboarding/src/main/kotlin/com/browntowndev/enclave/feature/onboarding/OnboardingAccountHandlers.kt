package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.billing.StartCheckoutSessionUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.security.RetryEntitlementCheckUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Maps the domain entitlement onto the plan step's presentation state. */
internal fun EntitlementState.toPlanUi(): OnboardingPlanUi =
    when (this) {
        is EntitlementState.Entitled -> OnboardingPlanUi.ENTITLED
        EntitlementState.NotEntitled -> OnboardingPlanUi.NOT_ENTITLED
        EntitlementState.SignedOut -> OnboardingPlanUi.SIGNED_OUT
        EntitlementState.Checking -> OnboardingPlanUi.UNKNOWN
        EntitlementState.Error -> OnboardingPlanUi.ERROR
    }

/**
 * Applies an entitlement reading to the plan step. A signed-in reading also
 * marks the sign-in step signed in; a signed-out reading clears it unless a
 * sign-in attempt is currently running. Step reconciliation for revoked
 * readings lives in [reconcileStepForEntitlement] (ENC-1451).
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
            OnboardingPlanUi.UNKNOWN,
            OnboardingPlanUi.ERROR,
            -> signInState
        }
    return copy(
        currentStep = reconcileStepForEntitlement(plan),
        planState = plan,
        signInState = nextSignInState,
        isRefreshingPlan = false,
        // ENC-1453: a checkout error belongs to the NOT_ENTITLED subscribe
        // body only; any other plan reading supersedes it.
        checkoutErrorMessage = if (plan == OnboardingPlanUi.NOT_ENTITLED) checkoutErrorMessage else null,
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

/**
 * Owns the Enclave Cloud checkout session for the plan step (ENC-1453).
 * Mirrors the paywall semantics in PaywallViewModel: a second tap while a
 * request is in flight is ignored, a success emits the checkout URL for
 * the route to open, and a failure surfaces the no-charge message inline
 * without navigating. Leaving the plan step invalidates the in-flight
 * request so a late success cannot open the browser off-step.
 */
internal class OnboardingCheckoutCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<OnboardingUiState>,
    private val startCheckoutSessionUseCase: StartCheckoutSessionUseCase,
    private val retryEntitlementCheckUseCase: RetryEntitlementCheckUseCase,
    private val errorHandler: ViewModelErrorHandler,
) {
    private val checkoutChannel = Channel<String>(Channel.BUFFERED)
    val checkoutUrlEvents: Flow<String> = checkoutChannel.receiveAsFlow()

    private var activeCheckoutRequest = 0
    private var awaitingCheckoutReturn = false

    fun onSubscribeClick() {
        if (uiState.value.isStartingCheckout) return
        val request = ++activeCheckoutRequest
        uiState.update { it.copy(isStartingCheckout = true, checkoutErrorMessage = null) }
        scope.launch {
            val result =
                try {
                    startCheckoutSessionUseCase()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorHandler.handleOnboardingFailure(
                        operationName = "onboarding.checkout.start",
                        userMessage = "",
                        cause = e,
                        devMessage = "onboarding_checkout_start_failed",
                    )
                    Result.failure(e)
                }
            result
                .onSuccess { url ->
                    if (request == activeCheckoutRequest) {
                        awaitingCheckoutReturn = true
                        uiState.update { it.copy(isStartingCheckout = false) }
                        checkoutChannel.trySend(url)
                    }
                }.onFailure {
                    if (request == activeCheckoutRequest) {
                        uiState.update {
                            it.copy(
                                isStartingCheckout = false,
                                checkoutErrorMessage = "Could not start checkout. No charge was made. Please try again.",
                            )
                        }
                    }
                }
        }
    }

    fun onCheckoutOpenFailed() {
        awaitingCheckoutReturn = false
        uiState.update { it.copy(checkoutErrorMessage = "Could not open checkout. No charge was made. Please try again.") }
    }

    fun onResume() {
        if (!awaitingCheckoutReturn) return
        awaitingCheckoutReturn = false
        retryEntitlementCheckUseCase()
    }

    fun invalidateCheckout() {
        activeCheckoutRequest++
        awaitingCheckoutReturn = false
        while (checkoutChannel.tryReceive().isSuccess) {
            Unit
        }
        uiState.update { it.copy(isStartingCheckout = false, checkoutErrorMessage = null) }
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
    private val refreshFlowMode: suspend () -> Unit = {},
) {
    init {
        observeEntitlementStateUseCase()
            .onEach { entitlement ->
                uiState.update { state -> state.withEntitlement(entitlement.toPlanUi()) }
                // ENC-1452: an entitled verdict landing while the wizard
                // still sits on the welcome step re-runs flow resolution,
                // so a placeholder SignedOut reading at start cannot
                // forfeit RESTORED. Past step 0 the refresh freeze keeps
                // the mode fixed (and the refresh itself returns early).
                val state = uiState.value
                if (entitlement is EntitlementState.Entitled &&
                    state.flowMode == OnboardingFlowModeUi.FULL &&
                    state.currentStep == 0
                ) {
                    scope.launch { refreshFlowMode() }
                }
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
