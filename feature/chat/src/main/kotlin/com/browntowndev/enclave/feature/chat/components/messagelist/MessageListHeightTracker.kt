package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Layout-phase height store for the message list (ENC-1096).
 *
 * The whole tracking protocol lives here so call sites stay declarative:
 * items record their measured height from a layout pass via
 * [heightTrackingModifier], and the bottom spacer queries the active turn's
 * content height via [activeTurnContentHeightPx]. Heights are plain Kotlin
 * state, never snapshot state: nothing here is read in Composition, so a
 * streaming height change triggers no recomposition.
 *
 * The tracker also holds the list viewport height (ENC-1100): the outer
 * container records it from its layout-pass constraints via
 * [viewportRecordingModifier] before measuring its content, and the
 * bottom spacer reads it in its own layout pass to derive the
 * active-interaction minimum height. This replaces the
 * `BoxWithConstraints` subcomposition that used to supply `maxHeight`.
 */
internal class MessageListHeightTracker {
    private val heights = mutableMapOf<String, Int>()

    /** Viewport height recorded by [viewportRecordingModifier]; 0 until the first layout pass. */
    var viewportHeight: Dp = 0.dp
        private set

    fun get(heightKey: String): Int? = heights[heightKey]

    fun recordHeight(
        heightKey: String,
        newHeightPx: Int,
    ) {
        val previous = heights[heightKey]
        if (!shouldCommitMessageHeightPx(previous, newHeightPx)) {
            return
        }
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
