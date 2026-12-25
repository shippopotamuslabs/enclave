package com.browntowndev.enclave.application.usecase.auth

import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.domain.model.auth.AccountPresence
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import com.browntowndev.enclave.domain.model.auth.deriveAccountPresence
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject

open class ObserveAccountPresenceUseCase
    @Inject
    constructor(
        private val authManager: AuthManagerPort,
        private val settingsPort: SettingsPort,
    ) {
        open operator fun invoke(): Flow<AccountPresence> =
            combine(authManager.authState, settingsPort.settingsFlow) { authState, settings ->
                deriveAccountPresence(
                    authenticated =
                        when (authState) {
                            is AuthState.Authenticated -> true
                            AuthState.Unauthenticated -> false
                            else -> null
                        },
                    choice = settings.accountPresenceChoice,
                )
            }.distinctUntilChanged()
    }

open class RecordAccountPresenceChoiceUseCase
    @Inject
    constructor(
        private val settingsPort: SettingsPort,
    ) {
        open suspend operator fun invoke(choice: AccountPresenceChoice) =
            settingsPort.updateAccountPresenceChoice(choice)
    }
