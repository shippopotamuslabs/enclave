package com.browntowndev.enclave.core.support.debuglog

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow

class DebugLogTest {
    @Test
    fun `all DebugLog levels are safe no-ops in unmocked JVM tests`() {
        assertDoesNotThrow {
            DebugLog.d("TestTag", "token=sk-1234567890abcdef user@example.com")
            DebugLog.i("TestTag", "info message")
            DebugLog.w("TestTag", "warn message")
            DebugLog.w("TestTag", "warn with throwable", IllegalStateException("user@example.com"))
            DebugLog.e("TestTag", "error message")
            DebugLog.e("TestTag", "error with throwable", RuntimeException("Authorization: Bearer secret-token-12345"))
        }
    }
}
