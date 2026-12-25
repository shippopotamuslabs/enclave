package com.browntowndev.enclave.application.usecase.auth

import com.browntowndev.enclave.application.port.repository.SettingsPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

open class ObserveOnboardingCompletedUseCase
    @Inject
    constructor(
        private val settingsPort: SettingsPort,
    ) {
        open operator fun invoke(): Flow<Boolean> =
            settingsPort.settingsFlow.map { it.onboardingCompleted }.distinctUntilChanged()
    }
