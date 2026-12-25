package com.browntowndev.enclave.application.usecase.auth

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
    fun `observe derives signed in from settled authenticated auth`() =
        runTest {
            val authManager = FakeAuthManager(signedInUser)
            val useCase = ObserveAccountPresenceUseCase(authManager, FakeSettingsPort())

            assertEquals(AccountPresence.SignedIn, useCase().first())
        }

    @Test
    fun `observe derives no account from settled unauthenticated auth`() =
        runTest {
            val authManager = FakeAuthManager(AuthState.Unauthenticated)
            val useCase =
                ObserveAccountPresenceUseCase(
                    authManager,
                    FakeSettingsPort(SettingsData(accountPresenceChoice = AccountPresenceChoice.SignedIn)),
                )

            assertEquals(AccountPresence.NoAccount, useCase().first())
        }

    @Test
    fun `observe follows persisted no-account choice while auth loads`() =
        runTest {
            val authManager = FakeAuthManager(AuthState.Loading)
            val useCase =
                ObserveAccountPresenceUseCase(
                    authManager,
                    FakeSettingsPort(SettingsData(accountPresenceChoice = AccountPresenceChoice.NoAccount)),
                )

            assertEquals(AccountPresence.NoAccount, useCase().first())
        }

    @Test
    fun `record writes the choice through the settings port`() =
        runTest {
            val settingsPort = FakeSettingsPort()
            val useCase = RecordAccountPresenceChoiceUseCase(settingsPort)

            useCase(AccountPresenceChoice.NoAccount)

            assertEquals(AccountPresenceChoice.NoAccount, settingsPort.settingsFlow.first().accountPresenceChoice)
        }
}
