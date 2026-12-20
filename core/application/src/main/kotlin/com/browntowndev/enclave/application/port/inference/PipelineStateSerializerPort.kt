package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.inference.PipelineState

/**
 * Port for serializing and deserializing pipeline state for WorkManager.
 */
interface PipelineStateSerializerPort {
    fun toJson(state: PipelineState): String

    fun fromJson(json: String): PipelineState
}
