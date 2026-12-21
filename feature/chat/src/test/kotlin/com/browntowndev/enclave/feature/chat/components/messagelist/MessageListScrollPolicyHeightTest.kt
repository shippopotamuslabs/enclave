package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("Message list scroll policy — height commit threshold")
class MessageListScrollPolicyHeightTest {
    @Test
    @DisplayName("SC-PERF-11 — shouldCommitMessageHeightPx rejects sub-threshold delta")
    fun scPerf11_rejectsSubThresholdDelta() {
        val result =
            shouldCommitMessageHeightPx(
                previousHeightPx = 100,
                newHeightPx = 103,
                minDeltaPx = 8,
            )

        assertFalse(result)
    }

    @Test
    @DisplayName("SC-PERF-12 — shouldCommitMessageHeightPx accepts first measurement")
    fun scPerf12_acceptsFirstMeasurement() {
        val result =
            shouldCommitMessageHeightPx(
                previousHeightPx = null,
                newHeightPx = 50,
                minDeltaPx = 8,
            )

        assertTrue(result)
    }

    @Test
    @DisplayName("SC-PERF-14 — MessageListLazyCacheWindow equals 360.dp")
    fun scPerf14_lazyCacheWindowIs360Dp() {
        assertEquals(360.dp, MessageListLazyCacheWindowDp)
    }

    @Test
    @DisplayName("SC-UI-01 — MessageListTopContentPadding keeps first row below the app bar")
    fun scUi01_topContentPaddingIs12Dp() {
        assertEquals(12.dp, MessageListTopContentPadding)
    }

    @Test
    @DisplayName("ENC-1096 — spacer element carries spacer height plus item spacing")
    fun enc1096_spacerElementIncludesItemSpacing() {
        // target 1000, active turn 400, spacing 12: spacer = 1000 - 400 - 12 = 588,
        // element = 588 + 12 = 600, so turn + element reaches the target exactly.
        val result =
            messageListBottomSpacerElementHeightPx(
                targetMinHeightPx = 1000f,
                activeTurnContentHeightPx = 400,
                itemSpacingPx = 12f,
            )

        assertEquals(600, result)
    }

    @Test
    @DisplayName("ENC-1096 — spacer element collapses to zero when the turn meets the target")
    fun enc1096_spacerElementCollapsesWhenTurnIsTall() {
        val result =
            messageListBottomSpacerElementHeightPx(
                targetMinHeightPx = 1000f,
                activeTurnContentHeightPx = 1200,
                itemSpacingPx = 12f,
            )

        assertEquals(0, result)
    }

    @Test
    @DisplayName("ENC-1096 — spacer element is zero when the target is not positive")
    fun enc1096_spacerElementZeroForNonPositiveTarget() {
        val result =
            messageListBottomSpacerElementHeightPx(
                targetMinHeightPx = 0f,
                activeTurnContentHeightPx = 0,
                itemSpacingPx = 12f,
            )

        assertEquals(0, result)
    }
}
