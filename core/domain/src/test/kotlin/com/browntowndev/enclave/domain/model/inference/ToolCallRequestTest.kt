package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ToolCallRequestTest {
    @Test
    fun `parameters carries plain decoded domain params supplied by the caller`() {
        val params = WebSearchParams(query = "test query")
        val request =
            ToolCallRequest(
                toolName = ToolDefinition.WEB_SEARCH.name,
                argumentsJson = """{"query": "test query"}""",
                provider = "OPENAI",
                modelType = ModelType.DEFAULT,
                parameters = params,
            )

        assertEquals(params, request.parameters)
    }

    @Test
    fun `parameters defaults to null when the caller did not decode arguments`() {
        val request =
            ToolCallRequest(
                toolName = ToolDefinition.WEB_SEARCH.name,
                argumentsJson = """{"query": "test query"}""",
                provider = "OPENAI",
                modelType = ModelType.DEFAULT,
            )

        assertNull(request.parameters)
    }

    @Test
    fun `copy preserves supplied parameters`() {
        val params = WebSearchParams(query = "test query")
        val request =
            ToolCallRequest(
                toolName = ToolDefinition.WEB_SEARCH.name,
                argumentsJson = """{"query": "test query"}""",
                provider = "OPENAI",
                modelType = ModelType.DEFAULT,
                parameters = params,
            )

        assertEquals(params, request.copy(modelId = "model-1").parameters)
    }
}
