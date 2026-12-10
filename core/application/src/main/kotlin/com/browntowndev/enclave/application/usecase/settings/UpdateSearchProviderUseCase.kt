package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.application.port.repository.SettingsPort
import javax.inject.Inject

open class UpdateSearchProviderUseCase
    @Inject
    constructor(
        private val settingsRepository: SettingsPort,
    ) {
        open suspend operator fun invoke(provider: SearchProvider) {
            settingsRepository.updateSearchProvider(provider)
        }
    }
