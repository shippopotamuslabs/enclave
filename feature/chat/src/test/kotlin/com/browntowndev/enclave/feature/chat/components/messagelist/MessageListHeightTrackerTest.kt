package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.runtime.derivedStateOf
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

    @Test
    @DisplayName("ENC-1324 — committed height growth collapses the spacer signal without eviction")
    fun enc1324_committedGrowthCollapsesSpacerSignal() {
        val tracker = MessageListHeightTracker()
        val heightKeys = listOf("chat-1:msg-1", "chat-1:msg-2")
        // Derived state stands in for the bottom spacer's layout-pass read:
        // it subscribes to whatever snapshot state the tracker exposes, so a
        // committed height change must be observable here with no remount.
        // On the pre-fix plain map this read subscribes to nothing, the
        // derived value stays cached, and the final assertion fails.
        val spacerElementHeightPx =
            derivedStateOf {
                messageListBottomSpacerElementHeightPx(
                    targetMinHeightPx = 1000f,
                    activeTurnContentHeightPx =
                        tracker.activeTurnContentHeightPx(
                            heightKeys = heightKeys,
                            itemSpacingPx = 12f,
                        ),
                    itemSpacingPx = 12f,
                )
            }

        tracker.recordHeight("chat-1:msg-1", 100)
        tracker.recordHeight("chat-1:msg-2", 100)
        // Content 212px: spacer 1000 - 212 - 12 = 776, element 776 + 12.
        assertEquals(788, spacerElementHeightPx.value)

        tracker.recordHeight("chat-1:msg-2", 104)
        assertEquals(788, spacerElementHeightPx.value)

        tracker.recordHeight("chat-1:msg-2", 1200)
        assertEquals(0, spacerElementHeightPx.value)
    }
}
