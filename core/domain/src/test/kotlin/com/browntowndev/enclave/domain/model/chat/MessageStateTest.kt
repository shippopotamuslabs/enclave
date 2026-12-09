package com.browntowndev.enclave.domain.model.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Tests for MessageState enum.
 */
class MessageStateTest {
    @Test
    fun messageState_hasExactlyFiveValues() {
        val values = MessageState.entries
        assertEquals(5, values.size)
    }
}
