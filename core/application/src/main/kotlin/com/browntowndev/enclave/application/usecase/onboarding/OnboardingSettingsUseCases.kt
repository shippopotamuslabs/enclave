package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.application.port.repository.SettingsPort
import javax.inject.Inject

class ConfirmAgeUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsPort,
    ) {
        suspend operator fun invoke() = settingsRepository.updateAgeConfirmed(true)
    }

class SetAutomaticErrorTrackingUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsPort,
    ) {
        suspend operator fun invoke(enabled: Boolean) = settingsRepository.updateAutomaticErrorTrackingEnabled(enabled)
    }

class CompleteOnboardingUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsPort,
    ) {
        suspend operator fun invoke() = settingsRepository.updateOnboardingCompleted(true)
    }
