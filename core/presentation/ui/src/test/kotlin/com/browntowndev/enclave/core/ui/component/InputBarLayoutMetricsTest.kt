package com.browntowndev.enclave.core.ui.component

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class InputBarLayoutMetricsTest {
    private val density = Density(1f)
    private val offered = Constraints(minWidth = 0, maxWidth = 1080, minHeight = 0, maxHeight = 2400)

    private fun resolve(
        constraints: Constraints = offered,
        attachmentHeight: androidx.compose.ui.unit.Dp = 0.dp,
        inputHeight: androidx.compose.ui.unit.Dp = 0.dp,
        maxHeightCollapsed: androidx.compose.ui.unit.Dp = 200.dp,
        expandFraction: Float,
        withDensity: Density = density,
    ): Constraints =
        with(withDensity) {
            resolveInputBarHeightConstraints(
                constraints = constraints,
                attachmentHeight = attachmentHeight,
                inputHeight = inputHeight,
                maxHeightCollapsed = maxHeightCollapsed,
                expandFraction = expandFraction,
            )
        }

    private fun fillsHeight(isExpandedTarget: Boolean, expandFraction: Float): Boolean =
        resolveInputBarExpandFillHeight(
            isExpandedTarget = isExpandedTarget,
            expandFraction = expandFraction,
        )

    private fun expandConstraints(
        constraints: Constraints = offered,
        fillHeight: Boolean,
    ): Constraints =
        resolveInputBarExpandHeightConstraints(constraints = constraints, fillHeight = fillHeight)

    private fun placement(
        constraints: Constraints = offered,
        fillHeight: Boolean,
        childHeight: Int,
    ): InputBarExpandPlacement =
        resolveInputBarExpandPlacement(
            constraints = constraints,
            fillHeight = fillHeight,
            childHeight = childHeight,
        )

    @Test
    fun `collapsed branch offers the collapsed range regardless of content height`() {
        val empty = resolve(expandFraction = 0f)
        assertEquals(112, empty.minHeight)
        assertEquals(200, empty.maxHeight)

        val tall = resolve(expandFraction = 0f, inputHeight = 100.dp, attachmentHeight = 40.dp)
        assertEquals(112, tall.minHeight)
        assertEquals(200, tall.maxHeight)
    }

    @Test
    fun `expanded branch is tight at 70 percent of the offered height`() {
        val resolved = resolve(expandFraction = 1f, inputHeight = 100.dp)
        assertEquals(1680, resolved.minHeight)
        assertEquals(1680, resolved.maxHeight)
    }

    @Test
    fun `intermediate branch lerps between collapsed and expanded heights`() {
        // Unconstrained content: 12 + 0 + 100 + 56 = 168dp collapsed;
        // expanded 1680; halfway is 924.
        val resolved = resolve(expandFraction = 0.5f, inputHeight = 100.dp)
        assertEquals(924, resolved.minHeight)
        assertEquals(924, resolved.maxHeight)
    }

    @Test
    fun `collapsed height clamps at the collapsed bounds`() {
        // Tiny content clamps up to minCollapsedHeight (112).
        val tiny = resolve(expandFraction = 0.5f, inputHeight = 0.dp)
        assertEquals((112 + 1680) / 2, tiny.minHeight)

        // Huge content clamps down to maxHeightCollapsed (200).
        val huge = resolve(expandFraction = 0.5f, inputHeight = 500.dp)
        assertEquals((200 + 1680) / 2, huge.minHeight)
    }

    @Test
    fun `unbounded offered height falls back to the collapsed height when expanded`() {
        val unbounded = Constraints(minWidth = 0, maxWidth = 1080, minHeight = 0, maxHeight = Constraints.Infinity)
        val resolved = resolve(constraints = unbounded, expandFraction = 1f, inputHeight = 100.dp)
        assertEquals(168, resolved.minHeight)
        assertEquals(168, resolved.maxHeight)
    }

    @Test
    fun `results coerce into the incoming height bounds`() {
        val short = Constraints(minWidth = 0, maxWidth = 1080, minHeight = 0, maxHeight = 150)
        val collapsed = resolve(constraints = short, expandFraction = 0f)
        assertEquals(112, collapsed.minHeight)
        assertEquals(150, collapsed.maxHeight)

        val expanded = resolve(constraints = short, expandFraction = 1f)
        assertEquals(105, expanded.minHeight)
        assertEquals(105, expanded.maxHeight)
    }

    @Test
    fun `density scales the dp math`() {
        val resolved = resolve(expandFraction = 1f, withDensity = Density(2f))
        assertEquals(1680, resolved.minHeight)

        val collapsed = resolve(expandFraction = 0f, withDensity = Density(2f))
        assertEquals(224, collapsed.minHeight)
        assertEquals(400, collapsed.maxHeight)
    }

    // Inner expand-height policy (ENC-1104), extracted alongside the
    // outer policy above.

    @Test
    fun `expand fill predicate fills while targeted or still in progress`() {
        assertEquals(false, fillsHeight(isExpandedTarget = false, expandFraction = 0f))
        assertEquals(true, fillsHeight(isExpandedTarget = false, expandFraction = 0.001f))
        assertEquals(true, fillsHeight(isExpandedTarget = false, expandFraction = 0.5f))
        assertEquals(true, fillsHeight(isExpandedTarget = false, expandFraction = 1f))

        // Targeted at fraction 0 (first expand frame): fills, unlike the
        // outer policy's fraction == 0f collapsed branch. See the
        // predicate's KDoc for why the two are not unified.
        assertEquals(true, fillsHeight(isExpandedTarget = true, expandFraction = 0f))
        assertEquals(true, fillsHeight(isExpandedTarget = true, expandFraction = 1f))

        // The progress test is > 0f, not != 0f.
        assertEquals(false, fillsHeight(isExpandedTarget = false, expandFraction = -0.1f))
    }

    @Test
    fun `fill raises minHeight to the bounded maxHeight`() {
        val bounded = Constraints(minWidth = 0, maxWidth = 1080, minHeight = 40, maxHeight = 2400)
        val resolved = expandConstraints(constraints = bounded, fillHeight = true)
        assertEquals(2400, resolved.minHeight)
        assertEquals(2400, resolved.maxHeight)
        assertEquals(1080, resolved.maxWidth)
    }

    @Test
    fun `fill is a no-op when the offered height is unbounded`() {
        val unbounded = Constraints(minWidth = 0, maxWidth = 1080, minHeight = 40, maxHeight = Constraints.Infinity)
        val resolved = expandConstraints(constraints = unbounded, fillHeight = true)
        assertEquals(40, resolved.minHeight)
        assertEquals(Constraints.Infinity, resolved.maxHeight)
    }

    @Test
    fun `wrap clears minHeight bounded and unbounded`() {
        val bounded = Constraints(minWidth = 0, maxWidth = 1080, minHeight = 40, maxHeight = 2400)
        val wrappedBounded = expandConstraints(constraints = bounded, fillHeight = false)
        assertEquals(0, wrappedBounded.minHeight)
        assertEquals(2400, wrappedBounded.maxHeight)

        val unbounded = Constraints(minWidth = 0, maxWidth = 1080, minHeight = 40, maxHeight = Constraints.Infinity)
        val wrappedUnbounded = expandConstraints(constraints = unbounded, fillHeight = false)
        assertEquals(0, wrappedUnbounded.minHeight)
        assertEquals(Constraints.Infinity, wrappedUnbounded.maxHeight)
    }

    @Test
    fun `fill placement reports the child height at offset zero`() {
        val bounded = Constraints(minWidth = 0, maxWidth = 1080, minHeight = 100, maxHeight = 200)
        // Even a child height outside the incoming bounds is reported
        // as-is: fill measured it tight, so this stays a pass-through.
        val resolved = placement(constraints = bounded, fillHeight = true, childHeight = 50)
        assertEquals(50, resolved.reportedHeight)
        assertEquals(0, resolved.yOffset)

        val measured = placement(fillHeight = true, childHeight = 2400)
        assertEquals(2400, measured.reportedHeight)
        assertEquals(0, measured.yOffset)
    }

    @Test
    fun `wrap placement reports the child height inside the incoming bounds`() {
        val resolved = placement(fillHeight = false, childHeight = 500)
        assertEquals(500, resolved.reportedHeight)
        assertEquals(0, resolved.yOffset)
    }

    @Test
    fun `wrap placement coerces below the incoming minHeight and centers`() {
        val bounded = Constraints(minWidth = 0, maxWidth = 1080, minHeight = 100, maxHeight = 200)
        // (100 - 75) / 2 truncates toward zero.
        val resolved = placement(constraints = bounded, fillHeight = false, childHeight = 75)
        assertEquals(100, resolved.reportedHeight)
        assertEquals(12, resolved.yOffset)
    }

    @Test
    fun `wrap placement coerces above the incoming maxHeight and centers`() {
        val bounded = Constraints(minWidth = 0, maxWidth = 1080, minHeight = 100, maxHeight = 200)
        // (200 - 225) / 2 truncates toward zero, not down.
        val resolved = placement(constraints = bounded, fillHeight = false, childHeight = 225)
        assertEquals(200, resolved.reportedHeight)
        assertEquals(-12, resolved.yOffset)
    }

    @Test
    fun `wrap placement coerces into an unbounded maxHeight`() {
        val unbounded = Constraints(minWidth = 0, maxWidth = 1080, minHeight = 100, maxHeight = Constraints.Infinity)
        val belowMin = placement(constraints = unbounded, fillHeight = false, childHeight = 75)
        assertEquals(100, belowMin.reportedHeight)
        assertEquals(12, belowMin.yOffset)

        val within = placement(constraints = unbounded, fillHeight = false, childHeight = 500)
        assertEquals(500, within.reportedHeight)
        assertEquals(0, within.yOffset)
    }
}
