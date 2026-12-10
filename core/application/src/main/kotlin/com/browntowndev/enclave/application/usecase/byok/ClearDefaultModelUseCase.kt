package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import javax.inject.Inject

open class ClearDefaultModelUseCase
    @Inject
    constructor(
        private val repository: DefaultModelPort,
    ) {
        open suspend operator fun invoke(modelType: ModelType) {
            repository.clearDefault(modelType)
        }
    }
