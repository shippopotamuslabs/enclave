package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.SettingsPort
import javax.inject.Inject

open class UpdateAllowMemoriesUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsPort,
    ) {
        open suspend operator fun invoke(allowed: Boolean) {
            settingsRepository.updateAllowMemories(allowed)
        }
    }
