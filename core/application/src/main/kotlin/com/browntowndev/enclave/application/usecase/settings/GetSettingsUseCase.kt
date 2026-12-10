package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.SettingsRepository
import javax.inject.Inject

open class GetSettingsUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
    ) {
        open operator fun invoke() = settingsRepository.settingsFlow
    }
