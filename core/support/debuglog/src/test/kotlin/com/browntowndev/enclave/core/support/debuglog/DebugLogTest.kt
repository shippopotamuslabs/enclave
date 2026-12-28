package com.browntowndev.enclave.core.support.debuglog

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(DebugLogTestApi::class)
class DebugLogTest {
    private data class Entry(
        val level: String,
        val tag: String,
        val message: String,
        val throwable: Throwable?,
    )

    private class RecordingSink : DebugLogSink {
        val entries = mutableListOf<Entry>()

        override fun d(
            tag: String,
            message: String,
        ) {
            entries += Entry("D", tag, message, null)
        }

        override fun i(
            tag: String,
            message: String,
        ) {
            entries += Entry("I", tag, message, null)
        }

        override fun w(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            entries += Entry("W", tag, message, throwable)
        }

        override fun e(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {
            entries += Entry("E", tag, message, throwable)
        }
    }

    @AfterEach
    fun tearDown() {
        DebugLog.resetForTesting()
    }

    @Test
    fun `scrubs tag, message, and throwable before forwarding to sink`() {
        val sink = RecordingSink()
        DebugLog.setSinkForTesting(sink)
        DebugLog.setDebugForTesting(true)

        DebugLog.d("user@example.com", "token=sk-1234567890abcdef")
        DebugLog.w(
            "tag /home/alice/secret",
            "Authorization: Bearer supersecretvalue123",
            IllegalStateException("email bob@example.com"),
        )
        DebugLog.e("E", "card 4111-1111-1111-1111", RuntimeException("api_key=abcdef123456"))

        assertEquals(3, sink.entries.size)
        sink.entries.forEach { entry ->
            assertFalse(entry.tag.contains("user@example.com"), entry.tag)
            assertFalse(entry.tag.contains("/home/alice/secret"), entry.tag)
            assertFalse(entry.message.contains("sk-1234567890abcdef"), entry.message)
            assertFalse(entry.message.contains("supersecretvalue123"), entry.message)
            assertFalse(entry.message.contains("4111-1111-1111-1111"), entry.message)
            entry.throwable?.message?.let { msg ->
                assertFalse(msg.contains("bob@example.com"), msg)
                assertFalse(msg.contains("abcdef123456"), msg)
            }
        }
    }

    @Test
    fun `d and i are suppressed when isDebug is false while w and e still emit`() {
        val sink = RecordingSink()
        DebugLog.setSinkForTesting(sink)
        DebugLog.setDebugForTesting(false)

        DebugLog.d("Tag", "debug")
        DebugLog.i("Tag", "info")
        DebugLog.w("Tag", "warn")
        DebugLog.e("Tag", "error")

        assertEquals(listOf("W", "E"), sink.entries.map { it.level })
        assertTrue(sink.entries.none { it.level == "D" || it.level == "I" })
    }

    @Test
    fun `setSinkForTesting and setDebugForTesting return previous values for restoration`() {
        val outerSink = RecordingSink()
        val innerSink = RecordingSink()
        DebugLog.setSinkForTesting(outerSink)
        DebugLog.setDebugForTesting(false)

        val previousSink = DebugLog.setSinkForTesting(innerSink)
        val previousDebug = DebugLog.setDebugForTesting(true)
        assertEquals(outerSink, previousSink)
        assertFalse(previousDebug)

        DebugLog.d("Tag", "inner-debug")
        DebugLog.setSinkForTesting(previousSink)
        DebugLog.setDebugForTesting(previousDebug)
        DebugLog.d("Tag", "outer-debug-suppressed")
        DebugLog.w("Tag", "outer-warn")

        assertEquals(listOf("D"), innerSink.entries.map { it.level })
        assertEquals(listOf("W"), outerSink.entries.map { it.level })
    }
}
