package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.io.File

class AgentLoopOpenAiResponseMapperTest {
    private val loggingPort = FakeLoggingPort()

    @Test
    fun `mapSession maps assistant raw_tool_calls to function_call input items`() {
        val mapped =
            AgentLoopOpenAiResponseMapper.mapSession(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "assistant-1",
                            role = Role.ASSISTANT,
                            content = "I'll search.",
                            metadataJson =
                                """{"raw_tool_calls":[{"id":"call_1","name":"web_search","arguments_json":"{\"query\":\"rust\"}"}]}""",
                        ),
                    ),
                imageUris = emptyList(),
                imageTargetIndex = -1,
                loggingPort = loggingPort,
                tag = "test",
                modelId = "gpt-4o",
            )

        val input =
            mapped.segments
                .filterIsInstance<ResponseWireSegment.Input>()
                .map { it.item }
        assertEquals(2, input.size)
        assertTrue(input[0].isEasyInputMessage())
        assertTrue(input[1].isFunctionCall())
        assertEquals("web_search", input[1].asFunctionCall().nameOrThrow())
        assertEquals("call_1", input[1].asFunctionCall().callIdOrThrow())
        assertEquals("""{"query":"rust"}""", input[1].asFunctionCall().argumentsOrThrow())
    }

    @Test
    @Tag("characterization")
    fun `mapSession image-bearing user message strips base64 data uri from text part`() {
        val imageFile = File.createTempFile("agent-loop-char", ".png")
        val pngSignature =
            intArrayOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).map { it.toByte() }.toByteArray()
        imageFile.writeBytes(pngSignature + ByteArray(32))

        val mapped =
            AgentLoopOpenAiResponseMapper.mapSession(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "u1",
                            role = Role.USER,
                            content = "Look: data:image/png;base64,iVBORw0KGgo=",
                        ),
                    ),
                imageUris = listOf(imageFile.toURI().toString()),
                imageTargetIndex = 0,
                loggingPort = loggingPort,
                tag = "test",
                modelId = "gpt-4o",
            )

        val item =
            mapped.segments
                .filterIsInstance<ResponseWireSegment.Input>()
                .map { it.item }
                .single()
        assertTrue(item.isMessage())
        val parts = item.asMessage().contentOrThrow()
        assertEquals(2, parts.size)
        assertTrue(parts[0].isInputText())
        assertEquals("Look: [image]", parts[0].asInputText().textOrThrow())
        assertTrue(parts[1].isInputImage())
    }

    @Test
    fun `mapSession maps tool result metadata to function_call_output`() {
        val mapped =
            AgentLoopOpenAiResponseMapper.mapSession(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "assistant-1",
                            role = Role.ASSISTANT,
                            content = "",
                            metadataJson =
                                """{"raw_tool_calls":[{"id":"call_xyz","name":"web_search","arguments_json":"{}"}]}""",
                        ),
                        AgentLoopMessage(
                            id = "tool-result-1",
                            role = Role.ASSISTANT,
                            content = """{"result":"ok"}""",
                            metadataJson = """{"call_id":"call_xyz"}""",
                        ),
                    ),
                imageUris = emptyList(),
                imageTargetIndex = -1,
                loggingPort = loggingPort,
                tag = "test",
                modelId = "gpt-4o",
            )

        val outputItem =
            mapped.segments
                .filterIsInstance<ResponseWireSegment.Input>()
                .map { it.item }
                .first { it.isFunctionCallOutput() }
        assertEquals("call_xyz", outputItem.asFunctionCallOutput().callId().orElse(null))
        assertTrue(outputItem.asFunctionCallOutput().outputOrThrow().toString().contains("""{"result":"ok"}"""))
    }

    @Test
    fun `mapSessionToResponseParams preserves OpenAI instructions and function_call replay`() {
        val mapped =
            AgentLoopOpenAiResponseMapper.mapSession(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(id = "sys", role = Role.SYSTEM, content = "Be concise."),
                        AgentLoopMessage(id = "u1", role = Role.USER, content = "Hello"),
                        AgentLoopMessage(
                            id = "a1",
                            role = Role.ASSISTANT,
                            content = "Searching.",
                            metadataJson =
                                """{"raw_tool_calls":[{"id":"call_1","name":"web_search","arguments_json":"{\"q\":\"kotlin\"}"}]}""",
                        ),
                    ),
                imageUris = emptyList(),
                imageTargetIndex = 1,
                loggingPort = loggingPort,
                tag = "test",
                modelId = "gpt-4o",
            )
        val wire = ResponseWireSegmentSupport.resolveForOpenAi(mapped.segments)
        val params =
            OpenAiRequestMapper.mapSessionToResponseParams(
                modelId = "gpt-4o",
                wire = wire,
                options = GenerationOptions(reasoningBudget = 0),
                availableTools = emptyList(),
            )

        assertEquals("Be concise.", params.instructions().orElse(null))
        val input = params.input().orElseThrow().asResponse()
        assertTrue(input.any { it.isFunctionCall() })
        assertFalse(input.any { it.isMessage() && it.asMessage().roleOrThrow().toString().contains("system") })
    }

    @Test
    fun `resolveForXai keeps system transcript in input instead of instructions`() {
        val mapped =
            AgentLoopOpenAiResponseMapper.mapSession(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(id = "sys", role = Role.SYSTEM, content = "Be concise."),
                        AgentLoopMessage(id = "u1", role = Role.USER, content = "Hello"),
                    ),
                imageUris = emptyList(),
                imageTargetIndex = 1,
                loggingPort = loggingPort,
                tag = "test",
                modelId = "grok-4.3",
            )
        val wire = ResponseWireSegmentSupport.resolveForXai(mapped.segments)
        val params =
            XaiRequestMapper.mapSessionToResponseParams(
                modelId = "grok-4.3",
                wire = wire,
                options = GenerationOptions(reasoningBudget = 0),
                availableTools = emptyList(),
            )

        assertFalse(params.instructions().isPresent)
        assertTrue(
            params
                .input()
                .orElseThrow()
                .toString()
                .contains("Be concise."),
        )
    }
}