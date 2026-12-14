package com.browntowndev.enclave.feature.chat.service

import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Maps vault decrypt failures to generation terminal states (TEST-03). The
 * mapped exception carries only the internal diagnostic message; user-facing
 * copy for decrypt failures lives in presentation (ENC-275).
 */
internal object ChatInferenceDecryptFailureMapper {
    fun toFailedState(modelType: ModelType): MessageGenerationState.Failed =
        MessageGenerationState.Failed(
            error =
                ActiveModelConfigurationDecryptException(
                    modelType = modelType,
                ),
            modelType = modelType,
        )
}
