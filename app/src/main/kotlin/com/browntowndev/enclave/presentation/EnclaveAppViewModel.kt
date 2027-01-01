package com.browntowndev.enclave.presentation

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.app.theme.toUi
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.decisionTrace
import com.browntowndev.enclave.application.telemetry.emitDecisionTraceSafely
import com.browntowndev.enclave.application.theme.ObserveThemePreferencesUseCase
import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.application.usecase.auth.ObserveOnboardingCompletedUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementRouteEventsUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.security.RetryEntitlementCheckUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.auth.AccountPresence
import com.browntowndev.enclave.domain.model.entitlement.EntitlementGateDisposition
import com.browntowndev.enclave.domain.model.entitlement.EntitlementRouteTarget
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.entitlement.entitlementGateDisposition
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.EntitlementStateKind
import com.browntowndev.enclave.domain.model.telemetry.toTraceKind
import com.browntowndev.enclave.domain.theme.ThemePreferences
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.presentation.navigation.EnclaveNavGraphArgs
import com.browntowndev.enclave.presentation.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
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
    SignIn,
}

enum class EntitlementRouteEvent {
    SignIn,
}

internal fun EntitlementRouteTarget.toPresentationEventOrNull(): EntitlementRouteEvent? =
    when (this) {
        EntitlementRouteTarget.SignIn -> EntitlementRouteEvent.SignIn
        EntitlementRouteTarget.Subscribe -> null
    }

// ENC-1450 correction: canonical disposition sets live beside the gate
// presentation. Call sites use these predicates instead of re-listing
// enum values.
internal fun EntitlementGatePresentation.mountsNavGraph(): Boolean =
    this == EntitlementGatePresentation.Bypass ||
        this == EntitlementGatePresentation.Admit ||
        this == EntitlementGatePresentation.SignIn

// ENC-1450 correction: deep links run only under Admit. Every other
// disposition parks the intent unhandled, so it can proceed once admission
// settles. Bypass parks too: chat stays unreachable mid-onboarding.
internal fun EntitlementGatePresentation.allowsDeepLinkHandling(): Boolean =
    this == EntitlementGatePresentation.Admit

// ENC-1450 correction: the NavHost start destination is onboarding unless
// the gate admits app content. Without this a cold-start SignIn (or a
// transient Bypass before persisted onboarding reads settle) composes the
// chat/download start destination until a later effect navigates away.
internal fun EntitlementGatePresentation.effectiveStartDestination(originalStartDestination: String): String =
    if (this == EntitlementGatePresentation.Admit) {
        originalStartDestination
    } else {
        Routes.ONBOARDING
    }

// ENC-1450 correction: copy nav args with the gate-effective start
// destination. Non-Admit gates start at onboarding, so a cold-start
// NavHost never composes chat or download content before routing runs.
internal fun EnclaveNavGraphArgs.withGateStartDestination(
    gate: EntitlementGatePresentation,
): EnclaveNavGraphArgs {
    val effectiveStart = gate.effectiveStartDestination(startDestination)
    return if (effectiveStart == startDestination) {
        this
    } else {
        EnclaveNavGraphArgs(
            startDestination = effectiveStart,
            modelsResult = modelsResult,
            errorMessage = errorMessage,
            hasProvidedDefault = hasProvidedDefault,
            refreshDownloadPlan = refreshDownloadPlan,
            isSharedChatImportAllowed = isSharedChatImportAllowed,
        )
    }
}

internal fun EntitlementGateDisposition.toPresentation(): EntitlementGatePresentation =
    when (this) {
        EntitlementGateDisposition.Bypass -> EntitlementGatePresentation.Bypass
        EntitlementGateDisposition.Loading -> EntitlementGatePresentation.Loading
        EntitlementGateDisposition.Error -> EntitlementGatePresentation.Error
        EntitlementGateDisposition.Paywall -> EntitlementGatePresentation.Paywall
        EntitlementGateDisposition.Admit -> EntitlementGatePresentation.Admit
        EntitlementGateDisposition.SignIn -> EntitlementGatePresentation.SignIn
    }

data class EnclaveAppUiState(
    val theme: ThemeUiState = ThemeUiState(),
    val entitlementGate: EntitlementGatePresentation = EntitlementGatePresentation.Loading,
    // ENC-1450: gate screens offer Sign out only to a SignedIn presence; a
    // fresh signed-out user on the loading screen has no session to end.
    val isSignedIn: Boolean = false,
    // ENC-1450 correction: raw entitlement verdict for completion
    // admission. Kept separate from the gate disposition, which lags the
    // persisted completed flag at onboarding-completion time.
    val isEntitled: Boolean = false,
)

// ENC-1450 correction: onboarding completion may navigate into the app
// only when the raw inputs already admit: SignedIn presence plus an
// Entitled verdict. The completed flag is deliberately not an input, so
// a not-entitled completer is denied even before the settled gate (which
// still reads Bypass) catches up. A denied completer stays on onboarding
// while the settled gate routes them.
internal fun EnclaveAppUiState.isCompletionAdmitted(): Boolean = isSignedIn && isEntitled

class EntitlementGateUseCases
    @Inject
    constructor(
        val observeState: ObserveEntitlementStateUseCase,
        val observeRouteEvents: ObserveEntitlementRouteEventsUseCase,
        val retryCheck: RetryEntitlementCheckUseCase,
        // Decision tracing (ENC-1354) rides this holder so the ViewModel
        // constructor stays within the parameter budget.
        val telemetry: Telemetry = NoopTelemetry,
        val clock: Clock = SystemClock(),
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
        init {
            traceStartupGate()
        }

        // ENC-1354: trace Checking entry/exit at the startup gate.
        // Emission failures never affect the gate itself.
        private fun traceStartupGate() {
            var previous: EntitlementState? = null
            var checkingSinceMs: Long? = null
            entitlementGateUseCases.observeState().onEach { state ->
                    val prev = previous
                    val now = entitlementGateUseCases.clock.currentTimeMillis()
                    if (state == EntitlementState.Checking && prev != EntitlementState.Checking) {
                        checkingSinceMs = now
                        val event =
                            decisionTrace(
                                clock = entitlementGateUseCases.clock,
                                point = DecisionTracePoint.GATE_ENTRY,
                                surface = DecisionSurface.STARTUP_GATE,
                                entitlementStateKind = EntitlementStateKind.CHECKING,
                                previousStateKind = prev?.toTraceKind(),
                            )
                        entitlementGateUseCases.telemetry.emitDecisionTraceSafely(event)
                    } else if (prev == EntitlementState.Checking && state != EntitlementState.Checking) {
                        val event =
                            decisionTrace(
                                clock = entitlementGateUseCases.clock,
                                point = DecisionTracePoint.GATE_EXIT,
                                surface = DecisionSurface.STARTUP_GATE,
                                entitlementStateKind = state.toTraceKind(),
                                previousStateKind = EntitlementStateKind.CHECKING,
                                latencyMs = checkingSinceMs?.let { (now - it).coerceAtLeast(0L) },
                            )
                        entitlementGateUseCases.telemetry.emitDecisionTraceSafely(event)
                        checkingSinceMs = null
                    }
                    previous = state
            }.launchIn(viewModelScope)
        }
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
                    isSignedIn = presence == AccountPresence.SignedIn,
                    isEntitled = entitlement is EntitlementState.Entitled,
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
