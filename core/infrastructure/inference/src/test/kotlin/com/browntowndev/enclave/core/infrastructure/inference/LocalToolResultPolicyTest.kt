package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.util.ContextWindowPlanner
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocalToolResultPolicyTest {
    @Test
    fun `evaluate appends stop warning even when truncation returns an error payload`() {
        val decision =
            LocalToolResultPolicy.evaluate(
                rawResultJson = """{"results":[{"title":"One","url":"https://example.com","content":"short"}]}""",
                contextWindowTokens = 2_000,
                promptContext =
                    PromptTokenContext(
                        systemPrompt = "x ".repeat(4_000),
                        history = listOf(ChatMessage(Role.USER, "hello")),
                        modelId = null,
                    ),
                transientToolResultTokens = 0,
            )

        assertTrue(
            decision.finalResult.contains("""{"error": "cannot read page, context window too full"}"""),
            "Expected tool result truncation to return a compact error payload.",
        )
        assertTrue(
            decision.finalResult.contains(ContextWindowPlanner.STOP_TOOLS_WARNING),
            "Expected stop-tools warning to be appended even when truncation returns an error payload.",
        )
        assertTrue(decision.contextFull)
        assertFalse(decision.shouldTrackTransientToolResult)
        assertTrue(decision.hasErrorPayload)
    }

    @Test
    fun `evaluate does not treat error string value as error payload`() {
        val decision =
            LocalToolResultPolicy.evaluate(
                rawResultJson = """{"chat_id":"chat-1","query":"error","total_results":0,"returned_results":0,"messages":[]}""",
                contextWindowTokens = 8_000,
                promptContext =
                    PromptTokenContext(
                        systemPrompt = "You can search chats.",
                        history = listOf(ChatMessage(Role.USER, "search this chat for error")),
                        modelId = null,
                    ),
                transientToolResultTokens = 0,
            )

        assertFalse(decision.hasErrorPayload)
        assertTrue(decision.shouldTrackTransientToolResult)
    }

    @Test
    fun `buildContextWindowExceededToolError escapes control characters in tool name`() {
        val result = LocalToolResultPolicy.buildContextWindowExceededToolError("web\nsearch\t\"x\"")

        val parsed = Json.parseToJsonElement(result).jsonObject
        assertEquals("web\nsearch\t\"x\"", parsed["tool"]?.jsonPrimitive?.content)
    }

    @Test
    fun `buildContextWindowExceededToolError returns a compact warning payload`() {
        val result = LocalToolResultPolicy.buildContextWindowExceededToolError("web_search")

        assertTrue(result.contains("tool_execution_failed"))
        assertTrue(result.contains("Context window exceeded"))
    }
}
