package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

interface SaveLocalModelMetadataUseCase {
    suspend operator fun invoke(metadata: LocalModelMetadata): Result<LocalModelId>
}

class SaveLocalModelMetadataUseCaseImpl
    @Inject
    constructor(
        private val localModelRepository: LocalModelPort,
    ) : SaveLocalModelMetadataUseCase {
        override suspend fun invoke(metadata: LocalModelMetadata): Result<LocalModelId> =
            suspendRunCatching {
                localModelRepository.saveLocalModelMetadata(metadata)
            }
    }
