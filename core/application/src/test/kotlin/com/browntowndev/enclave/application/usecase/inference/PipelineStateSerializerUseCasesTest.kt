package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.core.testing.FakePipelineStateSerializer
import com.browntowndev.enclave.domain.model.inference.PipelineState
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class PipelineStateSerializerUseCasesTest {
    private val serializer = FakePipelineStateSerializer()
    private val state =
        PipelineState(
            chatId = "chat-1",
            currentStep = PipelineStep.SYNTHESIS,
            userMessage = "hello",
            startTimeMs = 0L,
        )

    @Test
    fun serialize_delegatesToSerializerPort() {
        val json = SerializePipelineStateUseCase(serializer)(state)

        assertEquals("fake-pipeline-state-json", json)
        assertEquals(state, serializer.lastSerialized)
    }

    @Test
    fun restore_roundTripsSerializedState() {
        val json = SerializePipelineStateUseCase(serializer)(state)

        val restored = RestorePipelineStateUseCase(serializer)(json)

        assertEquals(state, restored)
    }

    @Test
    fun restore_propagatesSerializerFailure() {
        serializer.fromJsonFailure = IllegalArgumentException("Invalid JSON")

        assertThrows(IllegalArgumentException::class.java) {
            RestorePipelineStateUseCase(serializer)("not-json")
        }
    }
}
