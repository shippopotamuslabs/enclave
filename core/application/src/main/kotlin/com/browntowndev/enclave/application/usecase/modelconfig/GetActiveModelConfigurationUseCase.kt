package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import javax.inject.Inject

/** Thin boundary over active-model configuration loads (ENC-651). */
open class GetActiveModelConfigurationUseCase
    @Inject
    constructor(
        private val activeModelProvider: ActiveModelProviderPort,
    ) {
        open suspend fun getActiveConfiguration(modelType: ModelType): ActiveModelConfiguration? =
            activeModelProvider.getActiveConfiguration(modelType)

        open suspend fun getActiveConfigurationByOverride(override: ChatModelOverride): ActiveModelConfiguration? =
            activeModelProvider.getActiveConfigurationByOverride(override)
    }
