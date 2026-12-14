package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

interface DeleteLocalModelMetadataUseCase {
    suspend operator fun invoke(id: LocalModelId): Result<Unit>
}

class DeleteLocalModelMetadataUseCaseImpl
    @Inject
    constructor(
        private val localModelRepository: LocalModelPort,
    ) : DeleteLocalModelMetadataUseCase {
        override suspend fun invoke(id: LocalModelId): Result<Unit> =
            suspendRunCatching {
                localModelRepository.deleteLocalModelMetadata(id)
            }
    }
