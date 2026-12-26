package com.browntowndev.enclave.presentation

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.app.theme.toUi
import com.browntowndev.enclave.application.theme.ObserveThemePreferencesUseCase
import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.application.usecase.auth.ObserveOnboardingCompletedUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementRouteEventsUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.security.RetryEntitlementCheckUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.entitlement.EntitlementGateDisposition
import com.browntowndev.enclave.domain.model.entitlement.EntitlementRouteTarget
import com.browntowndev.enclave.domain.theme.ThemePreferences
import com.browntowndev.enclave.domain.model.entitlement.entitlementGateDisposition
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * UI state for theme configuration.
 * darkTheme is nullable - null means use system default.
 */
data class ThemeUiState(
    val darkTheme: Boolean? = null,
    val dynamicColor: Boolean = false,
)

enum class EntitlementGatePresentation {
    Bypass,
    Loading,
    Error,
    Paywall,
    Admit,
}

enum class EntitlementRouteEvent {
    SignIn,
}

internal fun EntitlementRouteTarget.toPresentationEventOrNull(): EntitlementRouteEvent? =
    when (this) {
        EntitlementRouteTarget.SignIn -> EntitlementRouteEvent.SignIn
        EntitlementRouteTarget.Subscribe -> null
    }

internal fun EntitlementGateDisposition.toPresentation(): EntitlementGatePresentation =
    when (this) {
        EntitlementGateDisposition.Bypass -> EntitlementGatePresentation.Bypass
        EntitlementGateDisposition.Loading -> EntitlementGatePresentation.Loading
        EntitlementGateDisposition.Error -> EntitlementGatePresentation.Error
        EntitlementGateDisposition.Paywall -> EntitlementGatePresentation.Paywall
        EntitlementGateDisposition.Admit -> EntitlementGatePresentation.Admit
    }

data class EnclaveAppUiState(
    val theme: ThemeUiState = ThemeUiState(),
    val entitlementGate: EntitlementGatePresentation = EntitlementGatePresentation.Loading,
)

class EntitlementGateUseCases
    @Inject
    constructor(
        val observeState: ObserveEntitlementStateUseCase,
        val observeRouteEvents: ObserveEntitlementRouteEventsUseCase,
        val retryCheck: RetryEntitlementCheckUseCase,
    )

/**
 * ViewModel that observes persisted theme preferences via a use case (ENC-7)
 * and provides theme configuration to the EnclaveApp composable.
 */
@HiltViewModel
class EnclaveAppViewModel
    @Inject
    constructor(
        observeThemePreferences: ObserveThemePreferencesUseCase,
        observeAccountPresenceUseCase: ObserveAccountPresenceUseCase,
        private val entitlementGateUseCases: EntitlementGateUseCases,
        observeOnboardingCompletedUseCase: ObserveOnboardingCompletedUseCase,
        val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        val entitlementRouteEvents: Flow<EntitlementRouteEvent> =
            entitlementGateUseCases.observeRouteEvents().mapNotNull { it.toPresentationEventOrNull() }

        fun onRetryEntitlementClick() {
            entitlementGateUseCases.retryCheck()
        }

        companion object {
            private const val SUBSCRIBE_TIMEOUT_MS = 5000L
        }

        val uiState: StateFlow<EnclaveAppUiState> =
            combine(
                observeThemePreferences().map { prefs -> prefs.toThemeUiState() },
                observeAccountPresenceUseCase(),
                entitlementGateUseCases.observeState(),
                observeOnboardingCompletedUseCase(),
            ) { theme, presence, entitlement, completed ->
                EnclaveAppUiState(
                    theme = theme,
                    entitlementGate = entitlementGateDisposition(presence, entitlement, completed).toPresentation(),
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
                initialValue = EnclaveAppUiState(),
            )

        internal var handledDeepLinkIntent: Intent? = null
            private set

        internal fun isDeepLinkHandled(intent: Intent): Boolean = handledDeepLinkIntent === intent

        internal fun markDeepLinkHandled(intent: Intent) {
            handledDeepLinkIntent = intent
        }
    }

private fun ThemePreferences.toThemeUiState(): ThemeUiState {
    val ui = toUi()
    return ThemeUiState(
        darkTheme =
            when (ui.colorMode) {
                com.browntowndev.enclave.core.ui.theme.EnclaveColorMode.System -> null
                com.browntowndev.enclave.core.ui.theme.EnclaveColorMode.Light -> false
                com.browntowndev.enclave.core.ui.theme.EnclaveColorMode.Dark -> true
            },
        dynamicColor = false,
    )
}
