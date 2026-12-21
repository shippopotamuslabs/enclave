package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout

/**
 * Layout-phase height store for the message list (ENC-1096).
 *
 * The whole tracking protocol lives here so call sites stay declarative:
 * items record their measured height from a layout pass via
 * [heightTrackingModifier], and the bottom spacer queries the active turn's
 * content height via [activeTurnContentHeightPx]. Heights are plain Kotlin
 * state, never snapshot state: nothing here is read in Composition, so a
 * streaming height change triggers no recomposition.
 */
internal class MessageListHeightTracker {
    private val heights = mutableMapOf<String, Int>()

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
