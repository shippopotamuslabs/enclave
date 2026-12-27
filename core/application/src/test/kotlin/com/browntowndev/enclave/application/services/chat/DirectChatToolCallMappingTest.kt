package com.browntowndev.enclave.application.services.chat

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DirectChatToolCallMappingTest {
    @Test
    fun `tool calls started maps to generation state with event model type`() {
        val calls = listOf(AgentToolCall("c1", "web_search", """{"query":"cats"}"""))

        val state =
            mapEvent(
                event = InferenceEvent.ToolCallsStarted(calls = calls, modelType = ModelType.MAIN),
                modelType = ModelType.DEFAULT,
            )

        assertEquals(MessageGenerationState.ToolCallsStarted(calls, ModelType.MAIN), state)
    }

    @Test
    fun `tool call finished maps to generation state with event model type`() {
        val state =
            mapEvent(
                event =
                    InferenceEvent.ToolCallFinished(
                        callId = "c1",
                        toolName = "web_search",
                        resultJson = """{"results":[]}""",
                        softFailure = true,
                        truncated = false,
                        durationMs = 11L,
                        modelType = ModelType.MAIN,
                    ),
                modelType = ModelType.DEFAULT,
            )

        assertEquals(
            MessageGenerationState.ToolCallFinished(
                callId = "c1",
                toolName = "web_search",
                resultJson = """{"results":[]}""",
                softFailure = true,
                truncated = false,
                durationMs = 11L,
                modelType = ModelType.MAIN,
            ),
            state,
        )
    }
}
