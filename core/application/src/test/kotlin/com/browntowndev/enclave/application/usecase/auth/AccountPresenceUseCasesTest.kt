package com.browntowndev.enclave.application.usecase.auth

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.auth.AccountPresence
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AccountPresenceUseCasesTest {
    private val signedInUser = AuthState.Authenticated(UserProfile("uid", "User", "u@example.com", null))

    @Test
    fun `settled authenticated wins over contradicting no-account choice`() =
        runTest {
            val authManager = FakeAuthManager(signedInUser)
            val settingsPort =
                FakeSettingsPort(SettingsData(accountPresenceChoice = AccountPresenceChoice.NoAccount))
            val useCase = ObserveAccountPresenceUseCase(authManager, settingsPort)

            useCase().test {
                assertEquals(AccountPresence.SignedIn, awaitItem())
                settingsPort.updateAccountPresenceChoice(AccountPresenceChoice.SignedIn)
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `settled unauthenticated wins over contradicting signed-in choice`() =
        runTest {
            val authManager = FakeAuthManager(AuthState.Unauthenticated)
            val settingsPort =
                FakeSettingsPort(SettingsData(accountPresenceChoice = AccountPresenceChoice.SignedIn))
            val useCase = ObserveAccountPresenceUseCase(authManager, settingsPort)

            useCase().test {
                assertEquals(AccountPresence.NoAccount, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `loading auth falls back to choice then settled auth wins`() =
        runTest {
            val authManager = FakeAuthManager(AuthState.Loading)
            val settingsPort =
                FakeSettingsPort(SettingsData(accountPresenceChoice = AccountPresenceChoice.NoAccount))
            val useCase = ObserveAccountPresenceUseCase(authManager, settingsPort)

            useCase().test {
                assertEquals(AccountPresence.NoAccount, awaitItem())
                authManager.setAuthState(signedInUser)
                assertEquals(AccountPresence.SignedIn, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `loading auth with signed-in choice derives signed in`() =
        runTest {
            val authManager = FakeAuthManager(AuthState.Loading)
            val settingsPort =
                FakeSettingsPort(SettingsData(accountPresenceChoice = AccountPresenceChoice.SignedIn))
            val useCase = ObserveAccountPresenceUseCase(authManager, settingsPort)

            useCase().test {
                assertEquals(AccountPresence.SignedIn, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `error auth falls back to no-account choice`() =
        runTest {
            val authManager = FakeAuthManager(AuthState.Error("boom"))
            val settingsPort =
                FakeSettingsPort(SettingsData(accountPresenceChoice = AccountPresenceChoice.NoAccount))
            val useCase = ObserveAccountPresenceUseCase(authManager, settingsPort)

            useCase().test {
                assertEquals(AccountPresence.NoAccount, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `loading auth without a choice fails closed to no account`() =
        runTest {
            val authManager = FakeAuthManager(AuthState.Loading)
            val useCase = ObserveAccountPresenceUseCase(authManager, FakeSettingsPort())

            useCase().test {
                assertEquals(AccountPresence.NoAccount, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `record updates port state`() =
        runTest {
            val settingsPort = FakeSettingsPort()
            val useCase = RecordAccountPresenceChoiceUseCase(settingsPort)

            useCase(AccountPresenceChoice.NoAccount)

            assertEquals(
                AccountPresenceChoice.NoAccount,
                settingsPort.settingsFlow.first().accountPresenceChoice,
            )
        }
}
