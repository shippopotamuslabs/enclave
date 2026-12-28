package com.browntowndev.enclave.feature.chat.service

import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatInferenceDecryptFailureMapperTest {
    @Test
    fun `maps decrypt failure to failed state with internal diagnostic message`() {
        val state = ChatInferenceDecryptFailureMapper.toFailedState(ModelType.DEFAULT)

        assertTrue(state is MessageGenerationState.Failed)
        val failed = state as MessageGenerationState.Failed
        assertTrue(failed.error is ActiveModelConfigurationDecryptException)
        assertEquals("Failed to decrypt model configuration", failed.error.message)
        assertEquals(ModelType.DEFAULT, failed.modelType)
    }
}
