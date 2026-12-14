package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

interface DeleteLocalModelConfigurationUseCase {
    suspend operator fun invoke(configurationId: LocalModelConfigurationId): Result<Unit>
}

class DeleteLocalModelConfigurationUseCaseImpl
    @Inject
    constructor(
        private val localModelRepository: LocalModelPort,
    ) : DeleteLocalModelConfigurationUseCase {
        override suspend fun invoke(configurationId: LocalModelConfigurationId): Result<Unit> =
            suspendRunCatching {
                localModelRepository.deleteConfiguration(configurationId)
            }
    }
