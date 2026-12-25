package com.browntowndev.enclave.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.auth.LogoutUseCase
import com.browntowndev.enclave.application.usecase.billing.StartCheckoutSessionUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PaywallUiState(
    val isStartingCheckout: Boolean = false,
    val checkoutUrl: String? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class PaywallViewModel
    @Inject
    constructor(
        private val startCheckoutSessionUseCase: StartCheckoutSessionUseCase,
        private val logoutUseCase: LogoutUseCase,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(PaywallUiState())
        val uiState: StateFlow<PaywallUiState> = _uiState.asStateFlow()

        fun onSubscribeClick() {
            if (_uiState.value.isStartingCheckout) return
            _uiState.update { it.copy(isStartingCheckout = true, errorMessage = null) }
            viewModelScope.launch {
                startCheckoutSessionUseCase()
                    .onSuccess { url -> _uiState.update { it.copy(isStartingCheckout = false, checkoutUrl = url) } }
                    .onFailure {
                        _uiState.update {
                            it.copy(
                                isStartingCheckout = false,
                                errorMessage = "Could not start checkout. Please try again.",
                            )
                        }
                    }
            }
        }

        fun onCheckoutUrlConsumed() {
            _uiState.update { it.copy(checkoutUrl = null) }
        }

        fun onSignOutClick() {
            viewModelScope.launch {
                logoutUseCase()
                    .onFailure {
                        _uiState.update { it.copy(errorMessage = "Could not sign out. Please try again.") }
                    }
            }
        }
    }
