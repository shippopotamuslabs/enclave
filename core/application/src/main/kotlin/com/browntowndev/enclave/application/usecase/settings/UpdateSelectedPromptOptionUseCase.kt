package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.settings.SystemPromptOption
import com.browntowndev.enclave.application.port.repository.SettingsPort
import javax.inject.Inject

open class UpdateSelectedPromptOptionUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsPort,
    ) {
        open suspend operator fun invoke(option: SystemPromptOption) {
            settingsRepository.updateSelectedPromptOption(option)
        }
    }
