package com.browntowndev.enclave.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.auth.LogoutUseCase
import com.browntowndev.enclave.application.usecase.billing.StartCheckoutSessionUseCase
import com.browntowndev.enclave.application.usecase.security.RetryEntitlementCheckUseCase
import com.browntowndev.enclave.core.ui.checkout.CheckoutCoordinator
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PaywallUiState(
    val isStartingCheckout: Boolean = false,
    val errorMessage: String? = null,
    val billingPeriod: PaywallBillingPeriod = PaywallBillingPeriod.MONTHLY,
    /**
     * Derived by the ViewModel from the selected period + pricing
     * availability (ENC-1375): non-null while Yearly is selected but
     * cannot check out. The subscribe guard and the recap slot both
     * consume this one value.
     */
    val yearlyBlockReason: String? = null,
)

/** Shown in the recap slot while Yearly cannot check out (ENC-1375). */
internal const val YEARLY_BILLING_UNAVAILABLE_MESSAGE =
    "Yearly billing isn't available yet. No charge was made. Choose Monthly to continue."

@HiltViewModel
class PaywallViewModel
    @Inject
    constructor(
        private val startCheckoutSessionUseCase: StartCheckoutSessionUseCase,
        private val logoutUseCase: LogoutUseCase,
        private val retryEntitlementCheckUseCase: RetryEntitlementCheckUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(PaywallUiState())
        val uiState: StateFlow<PaywallUiState> = _uiState.asStateFlow()

        private val checkoutCoordinator =
            CheckoutCoordinator(
                scope = viewModelScope,
                startCheckout = { startCheckoutSessionUseCase() },
                retryEntitlement = { retryEntitlementCheckUseCase() },
                applyCheckoutState = { starting, error ->
                    _uiState.update {
                        it.copy(isStartingCheckout = starting, errorMessage = error)
                    }
                },
                onStartException = { e ->
                    errorHandler.handleExpected(
                        operationName = "paywall.checkout.start",
                        userMessage = "",
                        cause = e,
                        errorType = appFailureErrorType(e),
                        devMessage = "paywall_checkout_start_failed",
                    )
                },
            )

        val checkoutUrlEvents: Flow<String> = checkoutCoordinator.checkoutUrlEvents

        fun onSubscribeClick() {
            // ENC-1375: only Monthly has a Stripe price today (see the
            // PaywallPricing blocker note); never start the monthly
            // checkout for a Yearly selection. The reason is already on
            // screen in the recap slot, so the tap is a silent no-op.
            if (_uiState.value.yearlyBlockReason != null) return
            checkoutCoordinator.subscribe()
        }

        fun onBillingPeriodSelected(period: PaywallBillingPeriod) {
            if (_uiState.value.isStartingCheckout) return
            _uiState.update {
                it.copy(
                    billingPeriod = period,
                    errorMessage = null,
                    yearlyBlockReason = yearlyBlockReasonFor(period),
                )
            }
        }

        fun onRefreshStatusClick() {
            if (_uiState.value.isStartingCheckout) return
            retryEntitlementCheckUseCase()
        }

        fun onCheckoutOpenFailed() = checkoutCoordinator.onCheckoutOpenFailed()

        fun onResume() = checkoutCoordinator.onResume()

        fun onSignOutClick() {
            checkoutCoordinator.invalidate()
            _uiState.update { PaywallUiState() }
            viewModelScope.launch {
                logoutUseCase()
                    .onFailure {
                        _uiState.update { it.copy(errorMessage = "Could not sign out. You are still signed in. Please try again.") }
                    }
            }
        }

        private fun yearlyBlockReasonFor(period: PaywallBillingPeriod): String? =
            when (period) {
                PaywallBillingPeriod.MONTHLY -> null
                PaywallBillingPeriod.YEARLY ->
                    if (PaywallPricing.DEFAULT.isYearlyAvailable) {
                        null
                    } else {
                        YEARLY_BILLING_UNAVAILABLE_MESSAGE
                    }
            }
    }
