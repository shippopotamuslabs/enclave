package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.SettingsPort
import javax.inject.Inject

open class SaveTavilyApiKeyUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsPort,
    ) {
        open suspend operator fun invoke(apiKey: String) {
            settingsRepository.saveTavilyApiKey(apiKey)
        }
    }
