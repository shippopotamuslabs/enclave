package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

interface SaveLocalModelConfigurationUseCase {
    suspend operator fun invoke(configuration: LocalModelConfiguration): Result<LocalModelConfigurationId>
}

class SaveLocalModelConfigurationUseCaseImpl
    @Inject
    constructor(
        private val localModelRepository: LocalModelPort,
    ) : SaveLocalModelConfigurationUseCase {
        override suspend fun invoke(configuration: LocalModelConfiguration): Result<LocalModelConfigurationId> =
            suspendRunCatching {
                localModelRepository.saveConfiguration(configuration)
            }
    }
