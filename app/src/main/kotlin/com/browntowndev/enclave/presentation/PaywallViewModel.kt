package com.browntowndev.enclave.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.auth.LogoutUseCase
import com.browntowndev.enclave.application.usecase.billing.StartCheckoutSessionUseCase
import com.browntowndev.enclave.application.usecase.security.RetryEntitlementCheckUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PaywallUiState(
    val isStartingCheckout: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
class PaywallViewModel
    @Inject
    constructor(
        private val startCheckoutSessionUseCase: StartCheckoutSessionUseCase,
        private val logoutUseCase: LogoutUseCase,
        private val retryEntitlementCheckUseCase: RetryEntitlementCheckUseCase,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(PaywallUiState())
        val uiState: StateFlow<PaywallUiState> = _uiState.asStateFlow()

        private val checkoutChannel = Channel<String>(Channel.BUFFERED)
        val checkoutUrlEvents: Flow<String> = checkoutChannel.receiveAsFlow()

        private var activeCheckoutRequest = 0
        private var awaitingCheckoutReturn = false

        fun onSubscribeClick() {
            if (_uiState.value.isStartingCheckout) return
            val request = ++activeCheckoutRequest
            _uiState.update { it.copy(isStartingCheckout = true, errorMessage = null) }
            viewModelScope.launch {
                startCheckoutSessionUseCase()
                    .onSuccess { url ->
                        if (request == activeCheckoutRequest) {
                            awaitingCheckoutReturn = true
                            _uiState.update { it.copy(isStartingCheckout = false) }
                            checkoutChannel.trySend(url)
                        }
                    }.onFailure {
                        if (request == activeCheckoutRequest) {
                            _uiState.update {
                                it.copy(
                                    isStartingCheckout = false,
                                    errorMessage = "Could not start checkout. No charge was made. Please try again.",
                                )
                            }
                        }
                    }
            }
        }

        fun onCheckoutOpenFailed() {
            awaitingCheckoutReturn = false
            _uiState.update { it.copy(errorMessage = "Could not open checkout. No charge was made. Please try again.") }
        }

        fun onResume() {
            if (!awaitingCheckoutReturn) return
            awaitingCheckoutReturn = false
            retryEntitlementCheckUseCase()
        }

        fun onSignOutClick() {
            activeCheckoutRequest++
            awaitingCheckoutReturn = false
            while (checkoutChannel.tryReceive().isSuccess) {
                Unit
            }
            _uiState.update { PaywallUiState() }
            viewModelScope.launch {
                logoutUseCase()
                    .onFailure {
                        _uiState.update { it.copy(errorMessage = "Could not sign out. You are still signed in. Please try again.") }
                    }
            }
        }
    }
