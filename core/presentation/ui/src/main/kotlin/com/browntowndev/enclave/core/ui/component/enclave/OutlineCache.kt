package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.semantics.shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/**
 * Shape-outline cache for [EnclaveSurfaceNode] (ENC-1114 review F3):
 * the outline is cached per (shape, size, layoutDirection), and
 * [invalidate] drops the entry so the next [outline] call re-creates
 * it under `observeReads`. [extraReads] runs inside the same
 * `observeReads` block as `createOutline`, so the node's single active
 * observation covers every read source; a second subscription would
 * replace the first (review F7).
 */
internal data class OutlineRequest(
    val density: Density,
    val shape: Shape,
    val size: Size,
    val layoutDirection: LayoutDirection,
    val extraReads: () -> Unit = {},
)

internal class OutlineCache {
    private var cachedShape: Shape? = null
    private var cachedSize: Size = Size.Unspecified
    private var cachedLayoutDirection: LayoutDirection? = null
    private var cachedOutline: Outline? = null
    private var tmpOutline: Outline? = null

    fun invalidate() {
        cachedShape = null
        cachedSize = Size.Unspecified
        cachedLayoutDirection = null
        cachedOutline = null
    }

    fun <T> outline(
        node: T,
        request: OutlineRequest,
    ): Outline where T : Modifier.Node, T : ObserverModifierNode {
        val density = request.density
        val shape = request.shape
        val size = request.size
        val layoutDirection = request.layoutDirection
        val extraReads = request.extraReads
        val cached = cachedOutline
        val shapeMatches = cachedShape == shape
        val sizeMatches = cachedSize == size
        val layoutDirectionMatches = cachedLayoutDirection == layoutDirection
        val isCacheValid = shapeMatches && sizeMatches && layoutDirectionMatches
        if (cached != null && isCacheValid) {
            return cached
        }
        node.observeReads {
            extraReads()
            tmpOutline = shape.createOutline(size, layoutDirection, density)
        }
        val outline = requireNotNull(tmpOutline) { "createOutline must produce an outline" }
        tmpOutline = null
        cachedOutline = outline
        cachedShape = shape
        cachedSize = size
        cachedLayoutDirection = layoutDirection
        return outline
    }
}
