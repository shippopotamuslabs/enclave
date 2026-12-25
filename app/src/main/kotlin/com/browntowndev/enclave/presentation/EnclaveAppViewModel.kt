package com.browntowndev.enclave.presentation

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.app.theme.toUi
import com.browntowndev.enclave.application.theme.ObserveThemePreferencesUseCase
import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.application.usecase.auth.ObserveOnboardingCompletedUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.entitlement.EntitlementGateDisposition
import com.browntowndev.enclave.domain.model.entitlement.entitlementGateDisposition
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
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

data class EnclaveAppUiState(
    val theme: ThemeUiState = ThemeUiState(),
    val entitlementGate: EntitlementGateDisposition = EntitlementGateDisposition.Loading,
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
        observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
        observeOnboardingCompletedUseCase: ObserveOnboardingCompletedUseCase,
        val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        companion object {
            private const val SUBSCRIBE_TIMEOUT_MS = 5000L
        }

        private val themeUiState: StateFlow<ThemeUiState> =
            observeThemePreferences()
                .map { prefs ->
                    val ui = prefs.toUi()
                    ThemeUiState(
                        darkTheme =
                            when (ui.colorMode) {
                                com.browntowndev.enclave.core.ui.theme.EnclaveColorMode.System -> null
                                com.browntowndev.enclave.core.ui.theme.EnclaveColorMode.Light -> false
                                com.browntowndev.enclave.core.ui.theme.EnclaveColorMode.Dark -> true
                            },
                        dynamicColor = false,
                    )
                }.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
                    initialValue = ThemeUiState(),
                )

        val uiState: StateFlow<EnclaveAppUiState> =
            combine(
                themeUiState,
                observeAccountPresenceUseCase(),
                observeEntitlementStateUseCase(),
                observeOnboardingCompletedUseCase(),
            ) { theme, presence, entitlement, completed ->
                EnclaveAppUiState(
                    theme = theme,
                    entitlementGate = entitlementGateDisposition(presence, entitlement, completed),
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
