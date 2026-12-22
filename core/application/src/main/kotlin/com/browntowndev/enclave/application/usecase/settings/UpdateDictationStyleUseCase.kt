package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import javax.inject.Inject

open class UpdateDictationStyleUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsPort,
    ) {
        open suspend operator fun invoke(style: DictationStyle) {
            settingsRepository.updateDictationStyle(style)
        }
    }
