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
 *
 * The `fraction == 0f` collapsed test here is deliberately not shared
 * with the inner expand-height policy below (ENC-1104): that policy
 * also fills while an expand is merely targeted. See
 * [resolveInputBarExpandFillHeight] for why the predicates differ.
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

/**
 * Whether the inner content Column fills the offered height for the
 * current expand-animation state (ENC-1104): while an expand is the
 * target, or while the fraction is still progressing toward either
 * target. Read in the Layout phase, then measured with
 * [resolveInputBarExpandHeightConstraints] and placed with
 * [resolveInputBarExpandPlacement].
 *
 * This predicate deliberately differs from the outer policy's
 * `fraction == 0f` collapsed test in [resolveInputBarHeightConstraints]
 * and cannot be unified with it without changing behavior: this policy
 * has the expanded target, the outer one does not. On the first expand
 * frame (targeted, fraction still 0) the outer policy still offers the
 * collapsed range, and filling forces the content to that range's max
 * instead of wrapping it at its natural height; collapsing the inner
 * test to `fraction != 0f` would flip that frame to wrap. Feeding the
 * target into the outer policy instead would need a branch between the
 * collapsed range and the 70%-of-max expanded height, which would also
 * change that frame. Both predicates are therefore kept as-is, but
 * co-located here so the two halves of the expand concept are read
 * together.
 */
internal fun resolveInputBarExpandFillHeight(
    isExpandedTarget: Boolean,
    expandFraction: Float,
): Boolean = isExpandedTarget || expandFraction > 0f

/**
 * Target constraints for measuring the inner content Column (ENC-1104).
 *
 * - Fill: replicates `fillMaxHeight(1f)` — raises minHeight to the
 *   bounded maxHeight; a no-op when the offered height is unbounded.
 * - Wrap: replicates the measure half of `wrapContentHeight()` —
 *   clears minHeight so the content chooses its height up to maxHeight.
 */
internal fun resolveInputBarExpandHeightConstraints(
    constraints: Constraints,
    fillHeight: Boolean,
): Constraints =
    if (fillHeight) {
        if (constraints.maxHeight != Constraints.Infinity) {
            constraints.copy(minHeight = constraints.maxHeight)
        } else {
            constraints
        }
    } else {
        constraints.copy(minHeight = 0)
    }

/** Reported height and vertical placement offset for a measured child. */
internal data class InputBarExpandPlacement(
    val reportedHeight: Int,
    val yOffset: Int,
)

/**
 * Post-measure placement for the inner content Column (ENC-1104).
 *
 * - Fill: reports the measured child height as-is, placed at offset 0.
 * - Wrap: reports the child height coerced into the incoming height
 *   bounds (still the incoming minHeight, not the cleared measure-time
 *   one) and centers the child vertically with
 *   `(reportedHeight - childHeight) / 2`, truncating toward zero, as
 *   `wrapContentHeight()` does.
 */
internal fun resolveInputBarExpandPlacement(
    constraints: Constraints,
    fillHeight: Boolean,
    childHeight: Int,
): InputBarExpandPlacement =
    if (fillHeight) {
        InputBarExpandPlacement(reportedHeight = childHeight, yOffset = 0)
    } else {
        val reportedHeight = childHeight.coerceIn(constraints.minHeight, constraints.maxHeight)
        InputBarExpandPlacement(
            reportedHeight = reportedHeight,
            yOffset = (reportedHeight - childHeight) / 2,
        )
    }
