package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Layout-phase height store for the message list (ENC-1096, ENC-1324).
 *
 * The whole tracking protocol lives here so call sites stay declarative:
 * items record their measured height from a layout pass via
 * [heightTrackingModifier], and the bottom spacer queries the active turn's
 * content height via [activeTurnContentHeightPx]. Nothing here is read in
 * Composition, so a streaming height change still triggers no recomposition.
 *
 * Committed heights are snapshot-backed ([heights] is a
 * `mutableStateMapOf`): they are written by item layout passes and read by
 * the spacer's layout pass. A snapshot read in the spacer's measure
 * subscribes only the spacer's layout node to the active-turn keys, so a
 * committed height change during streaming invalidates exactly the spacer
 * measure — the spacer collapses as soon as content passes the target,
 * without waiting for the row to leave and re-enter the cache window. The
 * spacer's remeasure only reads, so the pass converges; the writing item
 * is never invalidated by its own write because its threshold check reads
 * the plain [lastCommittedHeightPx] map, and a plain read subscribes
 * nothing. The snapshot map is written only on a commit (first measure or
 * a delta of at least 8px, [shouldCommitMessageHeightPx]), so the
 * threshold still bounds invalidation churn during streaming.
 *
 * The tracker also holds the list viewport height (ENC-1100): the outer
 * container records it from its layout-pass constraints via
 * [viewportRecordingModifier] before measuring its content, replacing
 * the `BoxWithConstraints` subcomposition that used to supply
 * `maxHeight`. The viewport is snapshot-backed for the same reason as the
 * heights: it is written by the container's layout pass but consumed by
 * the bottom spacer's layout pass, and a height-only resize (keyboard,
 * split screen) may not remeasure the last row on its own. Snapshot
 * backing makes a viewport change invalidate exactly the spacer's
 * measure; both sides still touch it only in the Layout phase, so nothing
 * recomposes. Query it via [activeInteractionMinHeight].
 */
internal class MessageListHeightTracker {
    // Snapshot-backed committed heights, read only by the spacer's layout
    // pass (and tests). The read/write split against the plain map below is
    // the ENC-1324 invariant: snapshot reads subscribe the spacer node;
    // plain reads subscribe nothing.
    private val heights = mutableStateMapOf<String, Int>()

    // Plain writer-side threshold memory. [recordHeight] runs inside the
    // recording item's own measure pass; reading snapshot state there would
    // subscribe that item to its own key and its commit write would
    // invalidate its own measure.
    private val lastCommittedHeightPx = mutableMapOf<String, Int>()

    /** Viewport height recorded by [viewportRecordingModifier]; 0 until the first layout pass. */
    private var viewportHeight: Dp by mutableStateOf(0.dp)

    fun get(heightKey: String): Int? = heights[heightKey]

    /** Active-interaction minimum height for the recorded viewport, via the scroll policy. */
    fun activeInteractionMinHeight(verticalContentPadding: Dp): Dp =
        activeInteractionMinHeight(
            viewportHeight = viewportHeight,
            verticalContentPadding = verticalContentPadding,
        )

    fun recordHeight(
        heightKey: String,
        newHeightPx: Int,
    ) {
        val previous = lastCommittedHeightPx[heightKey]
        if (!shouldCommitMessageHeightPx(previous, newHeightPx)) {
            return
        }
        lastCommittedHeightPx[heightKey] = newHeightPx
        heights[heightKey] = newHeightPx
    }

    /**
     * Modifier that records the offered max height as the viewport height
     * during its layout pass, before the content is measured, so layout
     * passes nested inside the content already see the current value.
     */
    fun viewportRecordingModifier(): Modifier =
        Modifier.layout { measurable, constraints ->
            viewportHeight = constraints.maxHeight.toDp()
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                placeable.placeRelative(0, 0)
            }
        }

    /** Modifier that records the modified node's measured height during its layout pass. */
    fun heightTrackingModifier(heightKey: String): Modifier =
        Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            recordHeight(heightKey, placeable.height)
            layout(placeable.width, placeable.height) {
                placeable.placeRelative(0, 0)
            }
        }

    /** Total height of the active turn's items, treating unmeasured items as zero. */
    fun activeTurnContentHeightPx(
        heightKeys: List<String>,
        itemSpacingPx: Float,
    ): Int =
        messageListActiveTurnContentHeightPx(
            itemHeightsPx = heightKeys.map { key -> get(key) ?: 0 },
            itemSpacingPx = itemSpacingPx,
        )
}

/**
 * Height-tracking modifier for one message row, remembered on both inputs
 * it captures.
 *
 * Tracker-capture discipline: the modifier returned by
 * [MessageListHeightTracker.heightTrackingModifier] captures its tracker
 * and height key for its whole lifetime. The tracker instance is replaced
 * when the chat id changes (`remember(chatId)` in `MessageList`), and the
 * height key alone does not change across that transition, so the tracker
 * must be a `remember` key alongside the height key. Dropping it would
 * keep recording heights into the orphaned old tracker while the bottom
 * spacer queries the new one.
 */
@Composable
internal fun rememberHeightTrackingModifier(
    heightKey: String,
    heightTracker: MessageListHeightTracker,
): Modifier =
    remember(heightKey, heightTracker) {
        heightTracker.heightTrackingModifier(heightKey)
    }

/**
 * Viewport-recording modifier for the message-list container, remembered
 * on the tracker it captures.
 *
 * Tracker-capture discipline: same rule as
 * [rememberHeightTrackingModifier]. The modifier captures its tracker for
 * its whole lifetime, and the tracker instance is replaced when the chat
 * id changes, so the tracker must be the `remember` key. Dropping it
 * would keep recording the viewport into the orphaned old tracker.
 */
@Composable
internal fun rememberViewportRecordingModifier(heightTracker: MessageListHeightTracker): Modifier =
    remember(heightTracker) {
        heightTracker.viewportRecordingModifier()
    }
