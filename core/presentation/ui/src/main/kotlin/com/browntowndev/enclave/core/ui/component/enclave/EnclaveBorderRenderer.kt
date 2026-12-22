package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.border
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSimple
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.semantics.shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.min

/**
 * Solid-color border renderer owned by [EnclaveSurfaceNode] — the single
 * upgrade point for the vendored border logic (review F2): it replicates
 * foundation 1.13.1 `BorderLogic` (pinned in
 * `gradle/libs.versions.toml`); on a foundation bump, diff this class
 * against the new `BorderLogic` and re-port any upstream fix. The logic
 * lives here rather than in node delegates because a
 * `DelegatingModifierNode` cannot chain multiple draw delegates safely
 * in 1.13.1 (`LayoutNodeDrawScope.nextDrawNode` walks the owner spine
 * child, skipping sibling delegates while dispatch invokes each —
 * content would redraw per delegate).
 *
 * Owns the generic-mask and rounded-path caches plus the offscreen
 * layer lifecycle; [resetCaches] mirrors the node's former
 * `resetOutlineCache` border invalidation (mask/rounded keys only —
 * the reusable `Path` buffers intentionally survive).
 */
internal class EnclaveBorderRenderer {
    private var borderLayer: GraphicsLayer? = null
    private var genericMaskPath: Path? = null
    private var genericMaskOutline: Outline.Generic? = null
    private var roundedBorderPath: Path? = null
    private var roundedBorderInsetPath: Path? = null
    private var lastRoundedRect: RoundRect? = null
    private var lastRoundedStrokeWidth: Float = Float.NaN

    fun resetCaches() {
        genericMaskOutline = null
        lastRoundedRect = null
        lastRoundedStrokeWidth = Float.NaN
    }

    fun release(graphicsContext: GraphicsContext) {
        borderLayer?.let {
            graphicsContext.releaseGraphicsLayer(it)
            borderLayer = null
        }
    }

    /**
     * Solid-color border replicating foundation 1.13.1 `BorderLogic`
     * (bounds = outline bounds, the default fix flag): width is ceiled,
     * stroke clamped to half the smaller bound, fill-area fallback when
     * the stroke consumes the shape.
     */
    fun ContentDrawScope.drawBorder(
        outline: Outline,
        width: Dp,
        color: Color,
        graphicsContext: () -> GraphicsContext,
    ) {
        val widthPx =
            when (width) {
                Dp.Hairline -> 1f
                Dp.Unspecified -> 0f
                else -> ceil(width.toPx())
            }
        if (widthPx <= 0f) return
        val bounds = outline.bounds
        if (bounds.isEmpty) return
        when (outline) {
            is Outline.Generic -> drawGenericBorder(outline, widthPx, color, graphicsContext)
            is Outline.Rounded -> drawRoundedBorder(outline, widthPx, color, bounds)
            is Outline.Rectangle -> drawRectangleBorder(widthPx, color, bounds)
        }
    }

    private fun strokeWidthPx(widthPx: Float, bounds: Rect): Float =
        min(ceil(widthPx.coerceAtLeast(0f)), ceil(bounds.minDimension / 2)).coerceAtLeast(0f)

    private fun fillArea(strokeWidth: Float, bounds: Rect): Boolean =
        (strokeWidth * 2) > bounds.minDimension

    private fun borderTopLeft(strokeWidth: Float, bounds: Rect): Offset {
        val halfStroke = strokeWidth / 2
        return Offset(bounds.left + halfStroke, bounds.top + halfStroke)
    }

    private fun borderSize(strokeWidth: Float, bounds: Rect): Size =
        Size(bounds.width - strokeWidth, bounds.height - strokeWidth)

    private fun ContentDrawScope.drawRectangleBorder(widthPx: Float, color: Color, bounds: Rect) {
        val stroke = strokeWidthPx(widthPx, bounds)
        val fill = fillArea(stroke, bounds)
        drawRect(
            color = color,
            topLeft = if (fill) bounds.topLeft else borderTopLeft(stroke, bounds),
            size = if (fill) bounds.size else borderSize(stroke, bounds),
            style = if (fill) Fill else Stroke(stroke),
        )
    }

    private fun ContentDrawScope.drawRoundedBorder(
        outline: Outline.Rounded,
        widthPx: Float,
        color: Color,
        bounds: Rect,
    ) {
        val roundRect = outline.roundRect
        if (roundRect.isSimple) {
            drawSimpleRoundedBorder(roundRect = roundRect, widthPx = widthPx, color = color, bounds = bounds)
        } else {
            drawNonSimpleRoundedBorder(roundRect = roundRect, widthPx = widthPx, color = color, bounds = bounds)
        }
    }

    private fun ContentDrawScope.drawSimpleRoundedBorder(
        roundRect: RoundRect,
        widthPx: Float,
        color: Color,
        bounds: Rect,
    ) {
        val stroke = strokeWidthPx(widthPx, bounds)
        val cornerRadius = roundRect.topLeftCornerRadius
        val halfStroke = stroke / 2
        when {
            fillArea(stroke, bounds) -> {
                drawRoundRect(
                    color = color,
                    topLeft = bounds.topLeft,
                    size = bounds.size,
                    cornerRadius = cornerRadius,
                )
            }
            cornerRadius.x < halfStroke -> {
                clipRect(
                    bounds.left + stroke,
                    bounds.top + stroke,
                    bounds.right - stroke,
                    bounds.bottom - stroke,
                    clipOp = ClipOp.Difference,
                ) {
                    drawRoundRect(
                        color = color,
                        topLeft = bounds.topLeft,
                        size = bounds.size,
                        cornerRadius = cornerRadius,
                    )
                }
            }
            else -> {
                drawRoundRect(
                    color = color,
                    topLeft = borderTopLeft(stroke, bounds),
                    size = borderSize(stroke, bounds),
                    cornerRadius = cornerRadius.shrunk(halfStroke),
                    style = Stroke(stroke),
                )
            }
        }
    }

    private fun CornerRadius.shrunk(value: Float): CornerRadius =
        CornerRadius(maxOf(0f, x - value), maxOf(0f, y - value))

    private fun ContentDrawScope.drawNonSimpleRoundedBorder(
        roundRect: RoundRect,
        widthPx: Float,
        color: Color,
        bounds: Rect,
    ) {
        val stroke = strokeWidthPx(widthPx, bounds)
        if (lastRoundedRect != roundRect || lastRoundedStrokeWidth != stroke) {
            val fill = fillArea(stroke, bounds)
            val path = (roundedBorderPath ?: Path().also { roundedBorderPath = it }).apply {
                reset()
                addRoundRect(roundRect)
                if (!fill) {
                    val insetPath =
                        (roundedBorderInsetPath ?: Path().also { roundedBorderInsetPath = it }).apply {
                            reset()
                            addRoundRect(
                                RoundRect(
                                    left = roundRect.left + stroke,
                                    top = roundRect.top + stroke,
                                    right = roundRect.right - stroke,
                                    bottom = roundRect.bottom - stroke,
                                    topLeftCornerRadius = roundRect.topLeftCornerRadius.shrunk(stroke),
                                    topRightCornerRadius = roundRect.topRightCornerRadius.shrunk(stroke),
                                    bottomLeftCornerRadius = roundRect.bottomLeftCornerRadius.shrunk(stroke),
                                    bottomRightCornerRadius = roundRect.bottomRightCornerRadius.shrunk(stroke),
                                ),
                            )
                        }
                    op(this, insetPath, PathOperation.Difference)
                }
            }
            lastRoundedRect = roundRect
            lastRoundedStrokeWidth = stroke
            roundedBorderPath = path
        }
        drawPath(requireNotNull(roundedBorderPath) { "Rounded border path missing" }, color)
    }

    private fun ContentDrawScope.drawGenericBorder(
        outline: Outline.Generic,
        widthPx: Float,
        color: Color,
        graphicsContext: () -> GraphicsContext,
    ) {
        val pathBounds = outline.path.getBounds()
        if (pathBounds.isEmpty) return
        val stroke = strokeWidthPx(widthPx, pathBounds)
        if (fillArea(stroke, pathBounds)) {
            drawPath(outline.path, color)
            return
        }
        val maskPath =
            if (genericMaskOutline === outline) {
                requireNotNull(genericMaskPath) { "Generic mask path missing" }
            } else {
                Path().apply {
                    addRect(pathBounds)
                    op(this, outline.path, PathOperation.Difference)
                }.also {
                    genericMaskPath = it
                    genericMaskOutline = outline
                }
            }
        val pathBoundsSize =
            IntSize(ceil(pathBounds.width).toInt(), ceil(pathBounds.height).toInt())
        val layer =
            borderLayer
                ?: graphicsContext().createGraphicsLayer().also { borderLayer = it }
        layer.compositingStrategy = CompositingStrategy.Offscreen
        translate(pathBounds.left, pathBounds.top) {
            layer.record(pathBoundsSize) {
                translate(-pathBounds.left, -pathBounds.top) {
                    drawPath(outline.path, color, style = Stroke(stroke * 2))
                    scale((size.width + 1) / size.width, (size.height + 1) / size.height) {
                        drawPath(maskPath, color, blendMode = BlendMode.Clear)
                    }
                }
            }
            drawLayer(layer)
        }
    }
}
