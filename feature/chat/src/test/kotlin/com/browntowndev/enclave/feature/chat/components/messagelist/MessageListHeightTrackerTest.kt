package com.browntowndev.enclave.feature.chat.components.messagelist

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("MessageListHeightTracker")
class MessageListHeightTrackerTest {
    private val heightKey = "chat-1:msg-1"

    @Test
    @DisplayName("SC-PERF-13 — height tracker ignores sub-8px oscillations")
    fun scPerf13_ignoresSubThresholdOscillations() {
        val tracker = MessageListHeightTracker()

        repeat(50) { iteration ->
            val heightPx = if (iteration % 2 == 0) 200 else 201
            tracker.recordHeight(heightKey, heightPx)
        }

        assertEquals(200, tracker.get(heightKey))
    }

    @Test
    @DisplayName("SC-PERF-13 — height tracker commits when delta meets threshold")
    fun scPerf13_commitsWhenDeltaMeetsThreshold() {
        val tracker = MessageListHeightTracker()
        tracker.recordHeight(heightKey, 200)

        tracker.recordHeight(heightKey, 208)

        assertEquals(208, tracker.get(heightKey))
    }

    @Test
    @DisplayName("ENC-1096 — active turn height sums tracked heights and spacing, unmeasured as zero")
    fun enc1096_activeTurnContentHeightPx() {
        val tracker = MessageListHeightTracker()
        tracker.recordHeight("chat-1:msg-1", 100)
        tracker.recordHeight("chat-1:msg-2", 200)

        val heightPx =
            tracker.activeTurnContentHeightPx(
                heightKeys = listOf("chat-1:msg-1", "chat-1:msg-2", "chat-1:msg-3"),
                itemSpacingPx = 12f,
            )

        assertEquals(324, heightPx)
    }
}
