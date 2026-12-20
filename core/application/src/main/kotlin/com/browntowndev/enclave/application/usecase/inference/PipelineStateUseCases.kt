package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.PipelineStateSerializerPort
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

/** Serializes initial pipeline state for the foreground-service handoff (ENC-781). */
class SerializePipelineStateUseCase
    @Inject
    constructor(
        private val pipelineStateSerializer: PipelineStateSerializerPort,
    ) {
        operator fun invoke(state: PipelineState): String = pipelineStateSerializer.toJson(state)
    }

/** Restores pipeline state from the foreground-service handoff payload (ENC-781). */
class RestorePipelineStateUseCase
    @Inject
    constructor(
        private val pipelineStateSerializer: PipelineStateSerializerPort,
    ) {
        operator fun invoke(json: String): PipelineState = pipelineStateSerializer.fromJson(json)
    }
