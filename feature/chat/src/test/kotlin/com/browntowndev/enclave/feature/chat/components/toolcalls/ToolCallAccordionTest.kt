package com.browntowndev.enclave.feature.chat.components.toolcalls

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.components.assistantresponse.resolveLiveToolWave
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
    fun `live wave resolves by ordinal so running updates reach the open sheet`() {
        val running =
            TranscriptSegmentUi.ToolCallsRow(ordinal = 3, label = "Running 1 tool call", isRunning = true, calls = emptyList())
        val completed =
            TranscriptSegmentUi.ToolCallsRow(ordinal = 3, label = "Performed 1 tool call", isRunning = false, calls = emptyList())
        assertSame(running, resolveLiveToolWave(listOf(running, completed), 3))
        assertSame(completed, resolveLiveToolWave(listOf(completed), 3))
        assertNull(resolveLiveToolWave(listOf(completed), 99))
        assertNull(resolveLiveToolWave(listOf(completed), null))
    }

    @Test
    fun `wave count subtext grammar`() {
        assertEquals("1 tool call", toolWaveCountText(1))
        assertEquals("4 tool calls", toolWaveCountText(4))
    }
}
