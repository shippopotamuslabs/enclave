package com.browntowndev.enclave.feature.chat.components.toolcalls

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Pins the ENC-1197 sheet accordion: one expanded card at a time. */
class ToolCallAccordionTest {
    @Test
    fun `first card starts expanded and tapping another collapses the first`() {
        var expanded: String? = "c1"
        expanded = nextExpandedCallId(expanded, "c2")
        assertEquals("c2", expanded)
    }

    @Test
    fun `tapping the expanded card collapses it`() {
        assertNull(nextExpandedCallId("c1", "c1"))
    }

    @Test
    fun `wave count subtext grammar`() {
        assertEquals("1 tool call", toolWaveCountText(1))
        assertEquals("4 tool calls", toolWaveCountText(4))
    }
}
