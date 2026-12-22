package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.shape
import androidx.compose.ui.unit.Dp

internal data class EnclaveHardShadowElement(
    private val offset: Dp,
    private val color: Color,
    private val shape: Shape,
) : ModifierNodeElement<EnclaveHardShadowNode>() {
    override fun create(): EnclaveHardShadowNode = EnclaveHardShadowNode(offset, color, shape)

    override fun update(node: EnclaveHardShadowNode) {
        node.offset = offset
        node.color = color
        node.shape = shape
        // update() fires only when this element is unequal to the previous
        // one (data-class equals), so invalidating here redraws exactly on
        // input change and never on equality (review F1). Node fields are
        // plain vars, not snapshot state: without this the node reuses the
        // stale shadow until an unrelated invalidation.
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "enclaveHardShadow"
    }
}

internal class EnclaveHardShadowNode(
    var offset: Dp,
    var color: Color,
    var shape: Shape,
) : Modifier.Node(), DrawModifierNode, ObserverModifierNode {

    private val outlineCache = OutlineCache()
    private var cachedPath: Path? = null
    private var cachedPathOutline: Outline? = null

    override fun onObservedReadsChanged() {
        outlineCache.invalidate()
        cachedPath = null
        cachedPathOutline = null
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val path = obtainPath()
        val offsetPx = offset.toPx()
        withTransform({ translate(left = offsetPx, top = offsetPx) }) {
            drawPath(path, color)
        }
        drawContent()
    }

    private fun ContentDrawScope.obtainPath(): Path {
        val outline =
            outlineCache.outline(
                node = this@EnclaveHardShadowNode,
                density = this,
                shape = shape,
                size = size,
                layoutDirection = layoutDirection,
            )
        val cached = cachedPath
        if (cached != null && cachedPathOutline === outline) {
            return cached
        }
        return Path().apply { addOutline(outline) }.also {
            cachedPath = it
            cachedPathOutline = outline
        }
    }
}
