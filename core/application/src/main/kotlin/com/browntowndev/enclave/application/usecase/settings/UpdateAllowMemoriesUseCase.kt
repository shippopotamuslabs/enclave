package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.SettingsRepository
import javax.inject.Inject

open class UpdateAllowMemoriesUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
    ) {
        open suspend operator fun invoke(allowed: Boolean) {
            settingsRepository.updateAllowMemories(allowed)
        }
    }
