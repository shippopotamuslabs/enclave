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
}
