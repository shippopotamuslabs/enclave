package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.backgroundColor
import androidx.compose.ui.semantics.shape
import androidx.compose.ui.unit.Dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeSpec
import com.browntowndev.enclave.core.ui.theme.LocalEnclaveTheme

/**
 * Element for [enclaveSurface]/[enclaveMenuSurface] (ENC-1114). Menu mode
 * is the explicit [isMenuSurface] flag (the fill resolves to
 * `surfaceRaised` from it — review F4); null
 * [shadowColor]/[shadowOffset]/[shape] resolve from the active spec in
 * the draw phase.
 */
internal data class EnclaveSurfaceElement(
    private val backgroundColor: Color?,
    private val borderColor: Color?,
    private val withShadow: Boolean,
    private val shadowColor: Color?,
    private val shadowOffset: Dp?,
    private val shape: Shape?,
    private val outlined: Boolean,
    private val isMenuSurface: Boolean,
) : ModifierNodeElement<EnclaveSurfaceNode>() {
    override fun create(): EnclaveSurfaceNode =
        EnclaveSurfaceNode(
            backgroundColor = backgroundColor,
            borderColor = borderColor,
            withShadow = withShadow,
            shadowColor = shadowColor,
            shadowOffset = shadowOffset,
            shape = shape,
            outlined = outlined,
            isMenuSurface = isMenuSurface,
        )

    override fun update(node: EnclaveSurfaceNode) {
        node.backgroundColor = backgroundColor
        node.borderColor = borderColor
        node.withShadow = withShadow
        node.shadowColor = shadowColor
        node.shadowOffset = shadowOffset
        node.shape = shape
        node.outlined = outlined
        node.isMenuSurface = isMenuSurface
        // update() fires only on element inequality (data-class equals),
        // so this invalidates exactly on input change — selection,
        // enabled, and animated-press corners reach the node here —
        // and never when equal (review F1). The outline cache keys on
        // (shape, size, layoutDirection) equality and the shadow path on
        // the outline instance, so they recompute only when the shape
        // actually changed.
        node.invalidateDraw()
        node.invalidateSemantics()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "enclaveSurface"
    }
}

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class EnclaveSurfaceNode(
    var backgroundColor: Color?,
    var borderColor: Color?,
    var withShadow: Boolean,
    var shadowColor: Color?,
    var shadowOffset: Dp?,
    var shape: Shape?,
    var outlined: Boolean,
    var isMenuSurface: Boolean,
) : Modifier.Node(),
    DrawModifierNode,
    CompositionLocalConsumerModifierNode,
    ObserverModifierNode,
    SemanticsModifierNode {

    override val isImportantForBounds: Boolean = false

    private val outlineCache = OutlineCache()
    private val borderRenderer = EnclaveBorderRenderer()
    private var lastShadowPath: Path? = null
    private var lastShadowOutline: Outline? = null

    override fun onAttach() {
        observeReads { currentValueOf(LocalEnclaveTheme) }
    }

    override fun onDetach() {
        borderRenderer.release(requireGraphicsContext())
    }

    override fun onObservedReadsChanged() {
        resetOutlineCache()
        invalidateDraw()
        invalidateSemantics()
        // Re-subscribe theme reads only; the cache reset above guarantees
        // the next draw misses in OutlineCache.outline, whose combined
        // theme+shape observeReads block then becomes the single active
        // observation again (review F7). Until that draw, the theme-only
        // subscription keeps theme changes observable.
        observeReads { currentValueOf(LocalEnclaveTheme) }
    }

    /** Resolved shape shared by [draw] and [applySemantics] (review F6). */
    private fun resolveShape(spec: EnclaveThemeSpec): Shape = shape ?: spec.shapes.panel

    /** Resolved fill shared by [draw] and [applySemantics] (review F6). */
    private fun resolveFillColor(spec: EnclaveThemeSpec): Color =
        if (isMenuSurface) {
            spec.colors.surfaceRaised
        } else {
            backgroundColor ?: spec.colors.surfaceRaised
        }

    override fun ContentDrawScope.draw() {
        val spec = currentValueOf(LocalEnclaveTheme)
        val resolvedShape = resolveShape(spec)
        val outline =
            outlineCache.outline(
                node = this@EnclaveSurfaceNode,
                density = this,
                shape = resolvedShape,
                size = size,
                layoutDirection = layoutDirection,
            ) {
                // Same observeReads block as the shape read inside
                // OutlineCache.outline: one active observation covers
                // theme and shape reads together (review F7).
                this@EnclaveSurfaceNode.currentValueOf(LocalEnclaveTheme)
            }
        // Draw order: shadow, shaped fill, content, border last — the
        // border paints over content edges, matching the shipped output
        // (screenshot goldens). Painting it under content changed pixels
        // at overlap spots (review F5 reverted on that evidence).
        if (withShadow && spec.elevations.useHardShadow) {
            val shadowPath = obtainShadowPath(outline)
            val offsetPx = (shadowOffset ?: spec.elevations.buttonShadowOffset).toPx()
            withTransform({ translate(left = offsetPx, top = offsetPx) }) {
                drawPath(shadowPath, shadowColor ?: spec.elevations.hardShadowColor)
            }
        }
        val fillColor = resolveFillColor(spec)
        if (resolvedShape === RectangleShape) {
            drawRect(fillColor)
        } else {
            drawOutline(outline, fillColor)
        }
        val border =
            resolveSurfaceBorder(
                policy = spec.surfacePolicy,
                colors = spec.colors,
                outlined = outlined,
                borderColor = borderColor,
            )
        drawContent()
        if (border != null) {
            with(borderRenderer) {
                drawBorder(
                    outline = outline,
                    width = border.width,
                    color = border.color,
                    graphicsContext = { this@EnclaveSurfaceNode.requireGraphicsContext() },
                )
            }
        }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        val spec = currentValueOf(LocalEnclaveTheme)
        shape = resolveShape(spec)
        backgroundColor = ColorProducer { resolveFillColor(spec) }
    }

    private fun obtainShadowPath(outline: Outline): Path {
        val cached = lastShadowPath
        if (cached != null && lastShadowOutline === outline) {
            return cached
        }
        return Path().apply { addOutline(outline) }.also {
            lastShadowPath = it
            lastShadowOutline = outline
        }
    }

    private fun resetOutlineCache() {
        outlineCache.invalidate()
        lastShadowPath = null
        lastShadowOutline = null
        borderRenderer.resetCaches()
    }
}
