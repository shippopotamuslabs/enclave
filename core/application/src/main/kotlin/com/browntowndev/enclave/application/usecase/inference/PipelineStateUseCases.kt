package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.repository.PipelineStatePort
import com.browntowndev.enclave.domain.model.inference.PipelineState
import javax.inject.Inject

/**
 * Pipeline-state entry points (ENC-523): driving services/executors
 * persist, restore, and clear pipeline state through use cases.
 */
class RecordPipelineStateUseCase
    @Inject
    constructor(
        private val pipelineStatePort: PipelineStatePort,
    ) {
        suspend operator fun invoke(
            chatId: String,
            state: PipelineState,
        ) = pipelineStatePort.persistPipelineState(chatId, state)
    }

class ClearPipelineStateUseCase
    @Inject
    constructor(
        private val pipelineStatePort: PipelineStatePort,
    ) {
        suspend operator fun invoke(chatId: String) = pipelineStatePort.clearPipelineState(chatId)
    }

class GetPipelineStateUseCase
    @Inject
    constructor(
        private val pipelineStatePort: PipelineStatePort,
    ) {
        suspend operator fun invoke(chatId: String) = pipelineStatePort.getPipelineState(chatId)
    }
