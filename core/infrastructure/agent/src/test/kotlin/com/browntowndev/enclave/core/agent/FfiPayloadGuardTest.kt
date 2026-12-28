package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Defense-in-depth FFI guard tests. Verifies caps are enforced before the model turn result
 * crosses the UniFFI boundary, preventing OOM during UTF-8 encoding of runaway provider output.
 */
class FfiPayloadGuardTest {
    @Test
    fun `capAssistantText returns null when input is null`() {
        assertNull(FfiPayloadGuard.capAssistantText(null))
    }

    @Test
    fun `capAssistantText returns input unchanged when under limit`() {
        val text = "normal assistant reply"
        assertSame(text, FfiPayloadGuard.capAssistantText(text))
    }

    @Test
    fun `capAssistantText returns input unchanged at exactly the limit`() {
        val text = "a".repeat(FfiPayloadGuard.MAX_ASSISTANT_TEXT_CHARS)
        val result = FfiPayloadGuard.capAssistantText(text)
        assertSame(text, result)
    }

    @Test
    fun `capAssistantText truncates and appends marker when over limit`() {
        val text = "x".repeat(FfiPayloadGuard.MAX_ASSISTANT_TEXT_CHARS + 100)
        val result = FfiPayloadGuard.capAssistantText(text)!!
        assertEquals(
            FfiPayloadGuard.MAX_ASSISTANT_TEXT_CHARS + FfiPayloadGuard.ASSISTANT_TEXT_TRUNCATION_MARKER.length,
            result.length,
        )
        assertTrue(result.endsWith(FfiPayloadGuard.ASSISTANT_TEXT_TRUNCATION_MARKER))
        assertTrue(result.startsWith("xxxx"))
    }

    @Test
    fun `capAssistantText logs a warning when truncating`() {
        val text = "y".repeat(FfiPayloadGuard.MAX_ASSISTANT_TEXT_CHARS + 1)
        withRecordingDebugLog { sink ->
            FfiPayloadGuard.capAssistantText(text)
            assertEquals(1, sink.warningCalls.size)
            val (tag, message) = sink.warningCalls[0]
            assertEquals("RustAgentEngineAdapter", tag)
            assertTrue(message.contains("FFI guard truncating assistantText"))
            assertTrue(message.contains("originalChars=${text.length}"))
        }
    }

    @Test
    fun `capAssistantText does not log when under limit`() {
        withRecordingDebugLog { sink ->
            FfiPayloadGuard.capAssistantText("short text")
            assertTrue(sink.warningCalls.isEmpty())
        }
    }

    @Test
    fun `capToolArgs returns input unchanged when under limit`() {
        val args = """{"q":"hello"}"""
        assertSame(args, FfiPayloadGuard.capToolArgs(args, toolName = "web_search"))
    }

    @Test
    fun `capToolArgs returns input unchanged at exactly the limit`() {
        val args = "a".repeat(FfiPayloadGuard.MAX_TOOL_ARGS_CHARS)
        assertSame(args, FfiPayloadGuard.capToolArgs(args, toolName = "append_blocks"))
    }

    @Test
    fun `capToolArgs replaces oversized args with synthetic error payload`() {
        val args = "z".repeat(FfiPayloadGuard.MAX_TOOL_ARGS_CHARS + 1)
        val result = FfiPayloadGuard.capToolArgs(args, toolName = "append_blocks")
        assertNotEquals(args, result)
        assertEquals(FfiPayloadGuard.TOOL_ARGS_TRUNCATED_PAYLOAD, result)
        assertTrue(result.contains("tool_arguments_exceeded_ffi_limit"))
    }

    @Test
    fun `capToolArgs logs a warning including tool name when replacing`() {
        val args = "z".repeat(FfiPayloadGuard.MAX_TOOL_ARGS_CHARS + 1)
        withRecordingDebugLog { sink ->
            FfiPayloadGuard.capToolArgs(args, toolName = "append_blocks")
            assertEquals(1, sink.warningCalls.size)
            val (tag, message) = sink.warningCalls[0]
            assertEquals("RustAgentEngineAdapter", tag)
            assertTrue(message.contains("FFI guard replacing oversized tool args"))
            assertTrue(message.contains("toolName=append_blocks"))
            assertTrue(message.contains("originalChars=${args.length}"))
        }
    }

    @Test
    fun `capToolArgs warning falls back to placeholder when tool name is null`() {
        val args = "z".repeat(FfiPayloadGuard.MAX_TOOL_ARGS_CHARS + 1)
        withRecordingDebugLog { sink ->
            FfiPayloadGuard.capToolArgs(args, toolName = null)
            assertEquals(1, sink.warningCalls.size)
            assertTrue(sink.warningCalls[0].second.contains("toolName=<unknown>"))
        }
    }

    @Test
    fun `capToolArgs does not log when under limit`() {
        withRecordingDebugLog { sink ->
            FfiPayloadGuard.capToolArgs("""{"ok":true}""", toolName = "x")
            assertTrue(sink.warningCalls.isEmpty())
        }
    }

    @Test
    fun `capAssistantText does not split a surrogate pair at the cut point`() {
        // Place an emoji (surrogate pair) so its high surrogate sits exactly at
        // index MAX-1: substring(0, MAX) would otherwise end with an unpaired
        // high surrogate that becomes U+FFFD during UTF-8 encoding at the FFI.
        val text = "a".repeat(FfiPayloadGuard.MAX_ASSISTANT_TEXT_CHARS - 1) + "🚀" + "tail"
        val result = FfiPayloadGuard.capAssistantText(text)!!
        val kept = result.removeSuffix(FfiPayloadGuard.ASSISTANT_TEXT_TRUNCATION_MARKER)
        assertFalse(kept.last().isHighSurrogate(), "cut must not strand a high surrogate")
        assertEquals(FfiPayloadGuard.MAX_ASSISTANT_TEXT_CHARS - 1, kept.length)
    }

    @Test
    fun `assistant text marker text references truncation`() {
        assertTrue(
            FfiPayloadGuard.ASSISTANT_TEXT_TRUNCATION_MARKER.contains("truncated", ignoreCase = true),
        )
    }

    @Test
    fun `tool args truncated payload is valid-shaped JSON sentinel`() {
        assertTrue(FfiPayloadGuard.TOOL_ARGS_TRUNCATED_PAYLOAD.startsWith("{"))
        assertTrue(FfiPayloadGuard.TOOL_ARGS_TRUNCATED_PAYLOAD.endsWith("}"))
        assertTrue(FfiPayloadGuard.TOOL_ARGS_TRUNCATED_PAYLOAD.contains("_client_error"))
    }

    @Test
    fun `assistant text and tool args cap cleanly without injected logger`() {
        val text = "x".repeat(FfiPayloadGuard.MAX_ASSISTANT_TEXT_CHARS + 1)
        val args = "y".repeat(FfiPayloadGuard.MAX_TOOL_ARGS_CHARS + 1)
        val capped = FfiPayloadGuard.capAssistantText(text)
        val cappedArgs = FfiPayloadGuard.capToolArgs(args, toolName = "x")
        assertFalse(capped == text)
        assertEquals(FfiPayloadGuard.TOOL_ARGS_TRUNCATED_PAYLOAD, cappedArgs)
    }
}
