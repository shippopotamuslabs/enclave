package com.browntowndev.enclave.core.ui.component

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp

object InputBarLayoutMetrics {
    val topPadding = 12.dp
    val actionRowHeight = 48.dp
    val actionRowBottomPadding = 8.dp
    val bottomRowReserve = actionRowHeight + actionRowBottomPadding
    val minCollapsedHeight = 112.dp
    val trailingActionReserve = 104.dp
    val expandChevronWidth = 40.dp

    /** Height the bar expands to, as a fraction of the offered max height. */
    const val EXPANDED_HEIGHT_FRACTION = 0.7f
}

/**
 * The UniversalInputBar height policy (ENC-1097) as a pure function:
 * given the measured attachment/input heights and the expand animation
 * fraction, returns [constraints] with the height bounds the bar must
 * be measured with.
 *
 * - Fraction 0 (collapsed): the content chooses its height inside
 *   [InputBarLayoutMetrics.minCollapsedHeight, maxHeightCollapsed].
 * - Fraction 1 (expanded): a tight height at
 *   [InputBarLayoutMetrics.EXPANDED_HEIGHT_FRACTION] of the offered max
 *   height; an unbounded offered height falls back to the collapsed
 *   height.
 * - In between: a tight height at the lerp of the collapsed and
 *   expanded heights.
 *
 * The collapsed height is the unconstrained content height
 * (top padding + attachments + input + bottom-row reserve) coerced
 * into the collapsed range. Every result is coerced into the incoming
 * height bounds, matching the heightIn / fillMaxHeight / height
 * modifiers this policy replaced.
 */
internal fun Density.resolveInputBarHeightConstraints(
    constraints: Constraints,
    attachmentHeight: Dp,
    inputHeight: Dp,
    maxHeightCollapsed: Dp,
    expandFraction: Float,
): Constraints {
    val unconstrainedHeight =
        InputBarLayoutMetrics.topPadding + attachmentHeight + inputHeight +
            InputBarLayoutMetrics.bottomRowReserve
    val collapsedHeight =
        unconstrainedHeight.coerceIn(InputBarLayoutMetrics.minCollapsedHeight, maxHeightCollapsed)
    val expandedHeight =
        if (constraints.maxHeight == Constraints.Infinity) {
            collapsedHeight
        } else {
            constraints.maxHeight.toDp() * InputBarLayoutMetrics.EXPANDED_HEIGHT_FRACTION
        }

    fun Dp.toCoercedPx(): Int = toPx().toInt().coerceIn(constraints.minHeight, constraints.maxHeight)

    return when (expandFraction) {
        0f -> {
            val minPx = InputBarLayoutMetrics.minCollapsedHeight.toCoercedPx()
            val maxPx = maxOf(minPx, maxHeightCollapsed.toCoercedPx())
            constraints.copy(minHeight = minPx, maxHeight = maxPx)
        }
        1f -> {
            val expandedPx = expandedHeight.toCoercedPx()
            constraints.copy(minHeight = expandedPx, maxHeight = expandedPx)
        }
        else -> {
            val currentPx = lerp(collapsedHeight, expandedHeight, expandFraction).toCoercedPx()
            constraints.copy(minHeight = currentPx, maxHeight = currentPx)
        }
    }
}
