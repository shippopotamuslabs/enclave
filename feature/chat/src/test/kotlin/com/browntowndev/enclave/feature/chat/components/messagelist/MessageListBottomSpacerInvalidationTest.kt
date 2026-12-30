package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-1324 — the snapshot-backed heights must remeasure the bottom spacer
 * inside a real [LazyColumn] when a tracked sibling grows in place.
 *
 * The growth below reads snapshot state only inside the growing child's own
 * layout pass, so no parent scope recomposes: this reproduces the streaming
 * condition, where a height change surfaces from layout and only a snapshot
 * read subscribed to the spacer's measure policy can invalidate the spacer.
 * With a plain (non-snapshot) heights map the spacer measure policy is
 * served from cache, the spacer keeps its initial height, and the probe
 * assertions after growth fail.
 *
 * All sizes are exact pixels imposed through layout constraints, so the
 * expectations do not depend on the Robolectric density.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class MessageListBottomSpacerInvalidationTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `spacer collapses in place when tracked sibling grows past target`() {
        val heightKey = "msg-1"
        val heightTracker = MessageListHeightTracker()
        // Read only inside the growing child's layout pass (see below), so
        // writing it invalidates that child's layout and nothing recomposes.
        val grownHeightPx: MutableState<Int> = mutableStateOf(INITIAL_CHILD_HEIGHT_PX)
        var grownTopPx = -1
        var grownHeightSeenPx = -1
        var probeTopPx = -1

        composeExtension.setContent {
            Box(
                modifier =
                    Modifier.fixedSizePx(VIEWPORT_WIDTH_PX, VIEWPORT_HEIGHT_PX)
                        .then(rememberViewportRecordingModifier(heightTracker = heightTracker)),
            ) {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item(key = "row-1") {
                        Column {
                            Spacer(
                                modifier =
                                    Modifier
                                        .then(
                                            rememberHeightTrackingModifier(
                                                heightKey = heightKey,
                                                heightTracker = heightTracker,
                                            ),
                                        )
                                        // Layout-phase growth: the state read
                                        // subscribes this node only. Changing
                                        // it never recomposes this Column or
                                        // the LazyColumn item scope.
                                        .layout { measurable, constraints ->
                                            val targetHeightPx = grownHeightPx.value
                                            val placeable =
                                                measurable.measure(
                                                    Constraints(
                                                        minWidth = 0,
                                                        maxWidth = constraints.maxWidth.coerceAtLeast(0),
                                                        minHeight = targetHeightPx,
                                                        maxHeight = targetHeightPx,
                                                    ),
                                                )
                                            layout(placeable.width, targetHeightPx) {
                                                placeable.placeRelative(0, 0)
                                            }
                                        }.onGloballyPositioned { coordinates ->
                                            grownTopPx = coordinates.positionInRoot().y.toInt()
                                            grownHeightSeenPx = coordinates.size.height
                                        },
                            )
                            MessageListBottomSpacer(
                                heightTracker = heightTracker,
                                activeTurnMessageHeightKeys = listOf(heightKey),
                                verticalContentPadding = 0.dp,
                                itemSpacing = 0.dp,
                            )
                            // Probe node after the spacer: its top sits at
                            // grown-child bottom + spacer height.
                            Spacer(
                                modifier =
                                    Modifier.fixedSizePx(0, PROBE_HEIGHT_PX)
                                        .onGloballyPositioned { coordinates ->
                                            probeTopPx = coordinates.positionInRoot().y.toInt()
                                        },
                            )
                        }
                    }
                }
            }
        }
        composeExtension.waitForIdle()

        assertEquals(INITIAL_CHILD_HEIGHT_PX, heightTracker.get(heightKey))
        assertEquals(INITIAL_CHILD_HEIGHT_PX, grownHeightSeenPx)
        val initialSpacerPx = probeTopPx - (grownTopPx + grownHeightSeenPx)
        // The absolute target line is not asserted: the Robolectric
        // composition root clamps the nominal fixed viewport height, so
        // only the spacer relation (positive here, zero after growth) holds.
        assertTrue(initialSpacerPx > 0, "spacer should start positive, was $initialSpacerPx")

        composeExtension.runOnIdle { grownHeightPx.value = GROWN_CHILD_HEIGHT_PX }
        composeExtension.waitForIdle()

        assertEquals(GROWN_CHILD_HEIGHT_PX, heightTracker.get(heightKey))
        assertEquals(GROWN_CHILD_HEIGHT_PX, grownHeightSeenPx)
        val collapsedSpacerPx = probeTopPx - (grownTopPx + grownHeightSeenPx)
        assertEquals(0, collapsedSpacerPx, "spacer must collapse once content passes the target")
        assertEquals(grownTopPx + grownHeightSeenPx, probeTopPx)
    }

    private companion object {
        const val VIEWPORT_WIDTH_PX = 400
        const val VIEWPORT_HEIGHT_PX = 600
        const val INITIAL_CHILD_HEIGHT_PX = 100
        const val GROWN_CHILD_HEIGHT_PX = 2000
        const val PROBE_HEIGHT_PX = 10
    }
}

private fun Modifier.fixedSizePx(
    widthPx: Int,
    heightPx: Int,
): Modifier =
    Modifier.layout { measurable, _ ->
        val placeable =
            measurable.measure(
                Constraints(
                    minWidth = widthPx,
                    maxWidth = widthPx,
                    minHeight = heightPx,
                    maxHeight = heightPx,
                ),
            )
        layout(widthPx, heightPx) { placeable.placeRelative(0, 0) }
    }
