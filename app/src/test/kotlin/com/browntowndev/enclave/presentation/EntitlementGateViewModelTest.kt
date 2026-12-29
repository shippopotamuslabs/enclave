package com.browntowndev.enclave.presentation

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.theme.ObserveThemePreferencesUseCase
import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.application.usecase.auth.ObserveOnboardingCompletedUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementRouteEventsUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.security.RetryEntitlementCheckUseCase
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.theme.FakeThemePreferencesPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementDenial
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class EntitlementGateViewModelTest {
    @JvmField
    @RegisterExtension
    val mainDispatcherRule = MainDispatcherRule(UnconfinedTestDispatcher())

    private val user = UserProfile(uid = "alice", displayName = "Alice", email = null, photoUrl = null)

    private fun viewModel(
        authManager: FakeAuthManager,
        entitlementPort: FakeEntitlementPort,
        settingsPort: FakeSettingsPort,
    ): EnclaveAppViewModel =
        EnclaveAppViewModel(
            observeThemePreferences = ObserveThemePreferencesUseCase(FakeThemePreferencesPort()),
            observeAccountPresenceUseCase = ObserveAccountPresenceUseCase(authManager, settingsPort),
            entitlementGateUseCases =
                EntitlementGateUseCases(
                    observeState = ObserveEntitlementStateUseCase(entitlementPort),
                    observeRouteEvents = ObserveEntitlementRouteEventsUseCase(entitlementPort),
                    retryCheck = RetryEntitlementCheckUseCase(entitlementPort),
                ),
            observeOnboardingCompletedUseCase = ObserveOnboardingCompletedUseCase(settingsPort),
            errorHandler = FakeViewModelErrorHandler(),
        )

    @Test
    fun `signed-in not entitled completed user enters the app on the docgen path`() =
        runTest {
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = FakeEntitlementPort(EntitlementState.NotEntitled),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Admit, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `signed-in checking entitlement gates to loading never paywall`() =
        runTest {
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = FakeEntitlementPort(EntitlementState.Checking),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Loading, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `signed-in failed entitlement enters the app and retry delegates to port`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Error)
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = entitlementPort,
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Admit, awaitItem())
                viewModel.onRetryEntitlementClick()
                assertEquals(1, entitlementPort.retryCount)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `downstream entitlement error keeps authenticated user admitted and unauthenticated routes to sign-in`() =
        runTest {
            val authedPort = FakeEntitlementPort(EntitlementState.Entitled(), isAuthenticated = { true })
            val authedVm =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = authedPort,
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            authedVm.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Admit, awaitItem())
                authedPort.reportEntitlementDenial(EntitlementDenial.SubscriptionRequired)
                assertEquals(EntitlementGatePresentation.Admit, authedVm.uiState.value.entitlementGate)
                cancelAndIgnoreRemainingEvents()
            }

            val unauthedPort = FakeEntitlementPort(EntitlementState.Entitled(), isAuthenticated = { false })
            val unauthedVm =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Unauthenticated),
                    entitlementPort = unauthedPort,
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            unauthedVm.entitlementRouteEvents.test {
                unauthedPort.reportEntitlementDenial(EntitlementDenial.SubscriptionRequired)
                assertEquals(EntitlementRouteEvent.SignIn, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }

            val revokedPort = FakeEntitlementPort(EntitlementState.Entitled(), isAuthenticated = { true })
            val revokedVm =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = revokedPort,
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            revokedVm.entitlementRouteEvents.test {
                revokedPort.reportEntitlementDenial(EntitlementDenial.Unauthenticated)
                assertEquals(EntitlementRouteEvent.SignIn, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `no account bypasses the gate even when not entitled`() =
        runTest {
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Unauthenticated),
                    entitlementPort = FakeEntitlementPort(EntitlementState.NotEntitled),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Bypass, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `unfinished onboarding bypasses the gate for signed-in users`() =
        runTest {
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = FakeEntitlementPort(EntitlementState.NotEntitled),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = false)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Bypass, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `live entitlement grant keeps the admitted user in the app`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.NotEntitled)
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = entitlementPort,
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Admit, awaitItem())
                entitlementPort.setEntitlementState(EntitlementState.Entitled())
                assertEquals(EntitlementGatePresentation.Admit, viewModel.uiState.value.entitlementGate)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `sign-out resets the gate to bypass`() =
        runTest {
            val authManager = FakeAuthManager(AuthState.Authenticated(user))
            val viewModel =
                viewModel(
                    authManager = authManager,
                    entitlementPort = FakeEntitlementPort(EntitlementState.NotEntitled),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Admit, awaitItem())
                authManager.setAuthState(AuthState.Unauthenticated)
                assertEquals(EntitlementGatePresentation.Bypass, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `account switch through signed-out loads instead of admitting`() =
        runTest {
            val authManager = FakeAuthManager(AuthState.Authenticated(user))
            val entitlementPort = FakeEntitlementPort(EntitlementState.NotEntitled)
            val viewModel =
                viewModel(
                    authManager = authManager,
                    entitlementPort = entitlementPort,
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Admit, awaitItem())
                entitlementPort.setEntitlementState(EntitlementState.SignedOut)
                assertEquals(EntitlementGatePresentation.Loading, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `cold start holds on loading while checking then admits when entitled`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Checking)
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = entitlementPort,
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Loading, awaitItem())
                entitlementPort.setEntitlementState(EntitlementState.Entitled())
                assertEquals(EntitlementGatePresentation.Admit, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `offline cold start exits loading on error instead of hanging on startup`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Checking)
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = entitlementPort,
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Loading, awaitItem())
                entitlementPort.setEntitlementState(EntitlementState.Error)
                assertEquals(EntitlementGatePresentation.Admit, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `checking holds the startup screen even when onboarding is incomplete`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Checking)
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = entitlementPort,
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = false)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Loading, awaitItem())
                entitlementPort.setEntitlementState(EntitlementState.Error)
                assertEquals(EntitlementGatePresentation.Bypass, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }
}
