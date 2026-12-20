package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.PipelineStateSerializerPort
import com.browntowndev.enclave.domain.model.inference.PipelineState
import com.browntowndev.enclave.domain.model.inference.PipelineStep

/**
 * [PipelineStateSerializerPort] fake (ENC-266). `toJson` remembers the state
 * and `fromJson` returns the last serialized state (or [fromJsonResult]
 * when set, or throws [fromJsonFailure] when set), so round-trip tests
 * control both directions explicitly.
 */
class FakePipelineStateSerializer : PipelineStateSerializerPort {
    var lastSerialized: PipelineState? = null
    var fromJsonResult: PipelineState? = null
    var fromJsonFailure: Throwable? = null
    val serializedJson = mutableListOf<String>()

    override fun toJson(state: PipelineState): String {
        lastSerialized = state
        return FAKE_JSON.also { serializedJson += it }
    }

    override fun fromJson(json: String): PipelineState =
        fromJsonFailure?.let { throw it }
            ?: fromJsonResult ?: lastSerialized
            ?: PipelineState(
                chatId = "",
                currentStep = PipelineStep.DRAFT_ONE,
                userMessage = "",
                startTimeMs = System.currentTimeMillis(),
            )

    private companion object {
        const val FAKE_JSON = "fake-pipeline-state-json"
    }
}
