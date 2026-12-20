package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.domain.util.escapeJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.InvocationTargetException

class ConversationErrorMapperTest {
    @Test
    fun executionFailed_includesToolNameAndMessage() {
        val json =
            ConversationErrorMapper.executionFailed(
                toolName = "web_search",
                throwable = IllegalStateException("boom"),
            )

        assertTrue(json.contains("\"tool\":\"web_search\""))
        assertTrue(json.contains("\"exception\":\"IllegalStateException\""))
        assertTrue(json.contains("\"message\":\"boom\""))
    }

    @Test
    fun toJson_contextWindowExceeded_delegatesToPolicy() {
        val json =
            ConversationErrorMapper.toJson(
                ConversationToolError.ContextWindowExceeded(toolName = "append_blocks"),
            )

        assertTrue(json.contains("tool_execution_failed"))
        assertTrue(json.contains("append_blocks"))
        assertTrue(json.contains("Context window exceeded"))
    }

    @Test
    fun rootCause_unwrapsInvocationTargetException() {
        val root = IllegalArgumentException("inner")
        val wrapped = InvocationTargetException(root)

        assertEquals(root, ConversationErrorMapper.rootCause(wrapped))
    }

    @Test
    fun executionFailed_escapesNewlinesAndTabsInMessage() {
        val json =
            ConversationErrorMapper.executionFailed(
                toolName = "web_search",
                throwable = IllegalStateException("line one\nline two\tend"),
            )

        val parsed = Json.parseToJsonElement(json).jsonObject
        assertEquals("line one\nline two\tend", parsed["message"]?.jsonPrimitive?.content)
    }

    @Test
    fun escapeJson_escapesQuotesAndBackslashes() {
        assertEquals("line\\\"break\\\\", escapeJson("line\"break\\"))
    }
}
