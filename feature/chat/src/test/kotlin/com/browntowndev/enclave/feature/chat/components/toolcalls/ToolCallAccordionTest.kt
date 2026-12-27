package com.browntowndev.enclave.feature.chat.components.toolcalls

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertSame
import com.browntowndev.enclave.feature.chat.ToolCallCardUi
import com.browntowndev.enclave.feature.chat.ToolCallStatusUi
import com.browntowndev.enclave.feature.chat.ToolIconUi
import com.browntowndev.enclave.feature.chat.ToolTintUi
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
        assertEquals("This turn - 1 call - 1.2s total", toolWaveHeaderSubtitle(listOf(card(durationMs = 1200L))))
        assertEquals(
            "This turn - 4 calls - 6.2s total",
            toolWaveHeaderSubtitle(
                listOf(
                    card(durationMs = 1800L),
                    card(durationMs = 2300L),
                    card(durationMs = 900L),
                    card(durationMs = 1200L),
                ),
            ),
        )
        assertEquals("This turn - 2 calls", toolWaveHeaderSubtitle(listOf(card(), card())))
    }

    @Test
    fun `result row initials derive from domain or title`() {
        assertEquals("EX", toolRowInitials("All about cats", "example.com"))
        assertEquals("PE", toolRowInitials("Cat care guide", "pets.example.org"))
        assertEquals("SC", toolRowInitials("Switch Click", null))
        assertTrue(isDomainLike("example.com"))
        assertFalse(isDomainLike("12"))
        assertFalse(isDomainLike(null))
    }

    @Test
    fun `preview section labels follow the tool family`() {
        assertEquals("Extract", toolPreviewLabel("web_extract"))
        assertEquals("Document preview", toolPreviewLabel("start_artifact"))
        assertEquals("Preview", toolPreviewLabel("some_future_tool"))
    }

    private fun card(durationMs: Long? = null) =
        ToolCallCardUi(
            callId = "c-$durationMs",
            toolName = "web_search",
            title = "Web search",
            iconToken = ToolIconUi.SEARCH,
            tintToken = ToolTintUi.SKY,
            status = ToolCallStatusUi.COMPLETED,
            summary = "summary",
            durationMs = durationMs,
        )
}
