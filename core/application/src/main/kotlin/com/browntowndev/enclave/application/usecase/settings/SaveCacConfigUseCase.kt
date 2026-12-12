package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.domain.model.settings.CacConfig
import javax.inject.Inject

open class SaveCacConfigUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsPort,
    ) {
        open suspend operator fun invoke(config: CacConfig) {
            settingsRepository.saveCacConfig(config)
        }
    }
