package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.application.port.repository.SettingsPort
import javax.inject.Inject

open class UpdateThemeUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsPort,
    ) {
        open suspend operator fun invoke(theme: AppTheme) {
            settingsRepository.updateTheme(theme)
        }
    }
