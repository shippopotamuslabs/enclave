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
import com.browntowndev.enclave.presentation.navigation.Routes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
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
    fun `signed-in not entitled completed user gates to paywall`() =
        runTest {
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = FakeEntitlementPort(EntitlementState.NotEntitled),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Paywall, awaitItem())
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
    fun `signed-in failed entitlement gates to error and retry delegates to port`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Error)
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = entitlementPort,
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Error, awaitItem())
                viewModel.onRetryEntitlementClick()
                assertEquals(1, entitlementPort.retryCount)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `downstream entitlement error routes authenticated to paywall and unauthenticated to sign-in`() =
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
                assertEquals(EntitlementGatePresentation.Paywall, awaitItem())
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
    fun `no account completed gates to sign-in even when not entitled`() =
        runTest {
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Unauthenticated),
                    entitlementPort = FakeEntitlementPort(EntitlementState.NotEntitled),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.SignIn, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `no account completed gates to sign-in even when entitled`() =
        runTest {
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Unauthenticated),
                    entitlementPort = FakeEntitlementPort(EntitlementState.Entitled()),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.SignIn, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `no account checking gates to loading without signed-in presence`() =
        runTest {
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Unauthenticated),
                    entitlementPort = FakeEntitlementPort(EntitlementState.Checking),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.test {
                val state = awaitItem()
                assertEquals(EntitlementGatePresentation.Loading, state.entitlementGate)
                assertFalse(state.isSignedIn)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `signed-in checking gates to loading with signed-in presence`() =
        runTest {
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = FakeEntitlementPort(EntitlementState.Checking),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.test {
                val state = awaitItem()
                assertEquals(EntitlementGatePresentation.Loading, state.entitlementGate)
                assertTrue(state.isSignedIn)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `no account checking keeps onboarding reachable when incomplete`() =
        runTest {
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Unauthenticated),
                    entitlementPort = FakeEntitlementPort(EntitlementState.Checking),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = false)),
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
    fun `live entitlement grant admits without restart`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.NotEntitled)
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = entitlementPort,
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Paywall, awaitItem())
                entitlementPort.setEntitlementState(EntitlementState.Entitled())
                assertEquals(EntitlementGatePresentation.Admit, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `sign-out gates to sign-in instead of bypass`() =
        runTest {
            val authManager = FakeAuthManager(AuthState.Authenticated(user))
            val viewModel =
                viewModel(
                    authManager = authManager,
                    entitlementPort = FakeEntitlementPort(EntitlementState.NotEntitled),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = true)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Paywall, awaitItem())
                authManager.setAuthState(AuthState.Unauthenticated)
                assertEquals(EntitlementGatePresentation.SignIn, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `account switch through signed-out routes to sign-in instead of loading`() =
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
                assertEquals(EntitlementGatePresentation.Paywall, awaitItem())
                entitlementPort.setEntitlementState(EntitlementState.SignedOut)
                assertEquals(EntitlementGatePresentation.SignIn, awaitItem())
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
    fun `offline cold start exits loading into error instead of admitting`() =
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
                assertEquals(EntitlementGatePresentation.Error, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `checking keeps onboarding reachable when onboarding is incomplete`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Checking)
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = entitlementPort,
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = false)),
                )
            viewModel.uiState.map { it.entitlementGate }.test {
                assertEquals(EntitlementGatePresentation.Bypass, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `completion admission admits signed-in entitled before the completed flag settles`() =
        runTest {
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = FakeEntitlementPort(EntitlementState.Entitled()),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = false)),
                )
            viewModel.uiState.test {
                val state = awaitItem()
                assertEquals(EntitlementGatePresentation.Bypass, state.entitlementGate)
                assertTrue(state.isCompletionAdmitted())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `completion admission denies the lag case when inputs are not entitled`() =
        runTest {
            val viewModel =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = FakeEntitlementPort(EntitlementState.NotEntitled),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = false)),
                )
            viewModel.uiState.test {
                val state = awaitItem()
                // Gate snapshot still reads Bypass here; raw inputs must deny.
                assertEquals(EntitlementGatePresentation.Bypass, state.entitlementGate)
                assertFalse(state.isCompletionAdmitted())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `completion admission denies no-account and checking inputs`() =
        runTest {
            val noAccount =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Unauthenticated),
                    entitlementPort = FakeEntitlementPort(EntitlementState.Entitled()),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = false)),
                )
            noAccount.uiState.test {
                assertFalse(awaitItem().isCompletionAdmitted())
                cancelAndIgnoreRemainingEvents()
            }

            val checking =
                viewModel(
                    authManager = FakeAuthManager(AuthState.Authenticated(user)),
                    entitlementPort = FakeEntitlementPort(EntitlementState.Checking),
                    settingsPort = FakeSettingsPort(SettingsData(onboardingCompleted = false)),
                )
            checking.uiState.test {
                assertFalse(awaitItem().isCompletionAdmitted())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `mounts nav graph predicate covers bypass admit and sign-in only`() {
        assertTrue(EntitlementGatePresentation.Bypass.mountsNavGraph())
        assertTrue(EntitlementGatePresentation.Admit.mountsNavGraph())
        assertTrue(EntitlementGatePresentation.SignIn.mountsNavGraph())
        assertFalse(EntitlementGatePresentation.Loading.mountsNavGraph())
        assertFalse(EntitlementGatePresentation.Error.mountsNavGraph())
        assertFalse(EntitlementGatePresentation.Paywall.mountsNavGraph())
    }

    @Test
    fun `deep links are handled only when the gate admits`() {
        assertTrue(EntitlementGatePresentation.Admit.allowsDeepLinkHandling())
        assertFalse(EntitlementGatePresentation.Bypass.allowsDeepLinkHandling())
        assertFalse(EntitlementGatePresentation.Loading.allowsDeepLinkHandling())
        assertFalse(EntitlementGatePresentation.Error.allowsDeepLinkHandling())
        assertFalse(EntitlementGatePresentation.Paywall.allowsDeepLinkHandling())
        assertFalse(EntitlementGatePresentation.SignIn.allowsDeepLinkHandling())
    }

    @Test
    fun `effective start destination keeps the original route only when admitted`() {
        assertEquals(Routes.CHAT, EntitlementGatePresentation.Admit.effectiveStartDestination(Routes.CHAT))
        assertEquals(
            Routes.MODEL_DOWNLOAD,
            EntitlementGatePresentation.Admit.effectiveStartDestination(Routes.MODEL_DOWNLOAD),
        )
        EntitlementGatePresentation.entries
            .filter { it != EntitlementGatePresentation.Admit }
            .forEach { gate ->
                assertEquals(
                    Routes.ONBOARDING,
                    gate.effectiveStartDestination(Routes.CHAT),
                    "gate $gate must not start at app content",
                )
            }
    }
}
