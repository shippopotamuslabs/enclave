package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

class ProvidedRequestMapperCharacterizationTest {
    private fun options(
        temperature: Float? = null,
        temperatureDisabled: Boolean = false,
        includeReasoning: Boolean = false,
    ): GenerationOptions =
        GenerationOptions(
            reasoningBudget = 0,
            temperature = temperature,
            temperatureDisabled = temperatureDisabled,
            includeReasoningContentOnRequest = includeReasoning,
        )

    private fun messagesOf(body: JsonObject): JsonArray = body["messages"] as JsonArray

    private fun roleAt(body: JsonObject, index: Int): String? =
        (messagesOf(body)[index] as JsonObject)["role"]?.jsonPrimitive?.contentOrNull

    @Test
    @Tag("characterization")
    fun `system and sidecar precede session messages when present`() {
        val body =
            ProvidedRequestMapper.buildRequestBody(
                catalogModelId = "model-1",
                promptInputs =
                    ProvidedPromptInputs(
                        sessionMessages =
                            listOf(
                                AgentLoopMessage(id = "m1", role = Role.USER, content = "hello"),
                            ),
                        systemPrompt = "Be helpful",
                        contextSidecars = "sidecar text",
                    ),
                availableTools = emptyList(),
                allowToolCall = false,
                options = options(),
            )

        assertEquals(3, messagesOf(body).size)
        assertEquals("system", roleAt(body, 0))
        assertEquals("system", roleAt(body, 1))
        assertEquals("user", roleAt(body, 2))
    }

    @Test
    @Tag("characterization")
    fun `blank system prompt and sidecars are omitted`() {
        val body =
            ProvidedRequestMapper.buildRequestBody(
                catalogModelId = "model-1",
                promptInputs =
                    ProvidedPromptInputs(
                        sessionMessages =
                            listOf(
                                AgentLoopMessage(id = "m1", role = Role.USER, content = "hello"),
                            ),
                        systemPrompt = " ",
                        contextSidecars = null,
                    ),
                availableTools = emptyList(),
                allowToolCall = false,
                options = options(),
            )

        assertEquals(1, messagesOf(body).size)
        assertEquals("user", roleAt(body, 0))
    }

    @Test
    @Tag("characterization")
    fun `temperature is emitted only when set and enabled`() {
        val enabled =
            ProvidedRequestMapper.buildRequestBody(
                catalogModelId = "model-1",
                promptInputs =
                    ProvidedPromptInputs(
                        sessionMessages = emptyList(),
                        systemPrompt = "",
                        contextSidecars = null,
                    ),
                availableTools = emptyList(),
                allowToolCall = false,
                options = options(temperature = 0.5f),
            )
        val disabled =
            ProvidedRequestMapper.buildRequestBody(
                catalogModelId = "model-1",
                promptInputs =
                    ProvidedPromptInputs(
                        sessionMessages = emptyList(),
                        systemPrompt = "",
                        contextSidecars = null,
                    ),
                availableTools = emptyList(),
                allowToolCall = false,
                options = options(temperature = 0.5f, temperatureDisabled = true),
            )

        assertEquals("0.5", enabled["temperature"]?.jsonPrimitive?.contentOrNull)
        assertNull(disabled["temperature"])
    }

    @Test
    @Tag("characterization")
    fun `tools are gated by allowToolCall`() {
        val allowed =
            ProvidedRequestMapper.buildRequestBody(
                catalogModelId = "model-1",
                promptInputs =
                    ProvidedPromptInputs(
                        sessionMessages = emptyList(),
                        systemPrompt = "",
                        contextSidecars = null,
                    ),
                availableTools = listOf(ToolDefinition.WEB_SEARCH),
                allowToolCall = true,
                options = options(),
            )
        val blocked =
            ProvidedRequestMapper.buildRequestBody(
                catalogModelId = "model-1",
                promptInputs =
                    ProvidedPromptInputs(
                        sessionMessages = emptyList(),
                        systemPrompt = "",
                        contextSidecars = null,
                    ),
                availableTools = listOf(ToolDefinition.WEB_SEARCH),
                allowToolCall = false,
                options = options(),
            )

        assertEquals("auto", allowed["tool_choice"]?.jsonPrimitive?.contentOrNull)
        assertTrue(allowed["tools"] is JsonArray)
        assertNull(blocked["tools"])
        assertNull(blocked["tool_choice"])
    }

    @Test
    @Tag("characterization")
    fun `tool result rows map to tool role with call id`() {
        val body =
            ProvidedRequestMapper.buildRequestBody(
                catalogModelId = "model-1",
                promptInputs =
                    ProvidedPromptInputs(
                        sessionMessages =
                            listOf(
                                AgentLoopMessage(
                                    id = "m1",
                                    role = Role.USER,
                                    content = "{\"ok\":true}",
                                    metadataJson = "{\"call_id\":\"call-1\"}",
                                ),
                            ),
                        systemPrompt = "",
                        contextSidecars = null,
                    ),
                availableTools = emptyList(),
                allowToolCall = false,
                options = options(),
            )
        val row = messagesOf(body)[0] as JsonObject

        assertEquals("tool", row["role"]?.jsonPrimitive?.contentOrNull)
        assertEquals("call-1", row["tool_call_id"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    @Tag("characterization")
    fun `assistant tool calls drop blank ids and reasoning replays only when enabled`() {
        val metadata =
            "{\"raw_tool_calls\":[" +
                "{\"id\":\"c1\",\"name\":\"web_search\",\"arguments_json\":\"{}\"}," +
                "{\"name\":\"ignored\",\"arguments_json\":\"{}\"} ]," +
                "\"provider_reasoning\":{\"reasoning_content\":\"because\"}}"
        val messages =
            listOf(
                AgentLoopMessage(id = "m1", role = Role.ASSISTANT, content = "", metadataJson = metadata),
            )

        val withoutReasoning =
            ProvidedRequestMapper.buildRequestBody(
                catalogModelId = "model-1",
                promptInputs =
                    ProvidedPromptInputs(
                        sessionMessages = messages,
                        systemPrompt = "",
                        contextSidecars = null,
                    ),
                availableTools = emptyList(),
                allowToolCall = false,
                options = options(),
            )
        val withReasoning =
            ProvidedRequestMapper.buildRequestBody(
                catalogModelId = "model-1",
                promptInputs =
                    ProvidedPromptInputs(
                        sessionMessages = messages,
                        systemPrompt = "",
                        contextSidecars = null,
                    ),
                availableTools = emptyList(),
                allowToolCall = false,
                options = options(includeReasoning = true),
            )
        val plainRow = messagesOf(withoutReasoning)[0] as JsonObject
        val reasoningRow = messagesOf(withReasoning)[0] as JsonObject
        val toolCalls = plainRow["tool_calls"] as JsonArray

        assertEquals(1, toolCalls.size)
        assertNull(plainRow["reasoning_content"])
        assertEquals("because", reasoningRow["reasoning_content"]?.jsonPrimitive?.contentOrNull)
    }
}
