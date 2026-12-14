package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

interface SaveApiModelConfigurationUseCase {
    suspend operator fun invoke(configuration: ApiModelConfiguration): Result<ApiModelConfigurationId>
}

class SaveApiModelConfigurationUseCaseImpl
    @Inject
    constructor(
        private val apiModelRepository: ApiModelPort,
    ) : SaveApiModelConfigurationUseCase {
        override suspend fun invoke(configuration: ApiModelConfiguration): Result<ApiModelConfigurationId> {
            apiModelRepository.getCredentialsById(configuration.apiCredentialsId)
                ?: return Result.failure(IllegalArgumentException("Parent credentials not found"))

            return suspendRunCatching {
                apiModelRepository.saveConfiguration(configuration)
            }
        }
    }
