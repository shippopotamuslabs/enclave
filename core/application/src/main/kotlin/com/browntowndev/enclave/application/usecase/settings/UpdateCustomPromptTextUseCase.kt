package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.SettingsPort
import javax.inject.Inject

open class UpdateCustomPromptTextUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsPort,
    ) {
        open suspend operator fun invoke(text: String) {
            settingsRepository.updateCustomPromptText(text)
        }
    }
